// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.mixin.NoiseGeneratorFluidAccessor;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyChunkGenerator;
import com.jeladastudios.ftsgeology.worldgen.terrain.RiverDensity;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.Util;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.LongAdder;

/**
 * The relief world's generator: every chunk filled straight from the ground's tiles ({@link ReliefGround}) with the
 * rivers cut in, a section that lies wholly under the ground filled in one go, and only the sections the surface
 * passes through block by block. No density is interpolated and no aquifer is asked: the sea is laid where the
 * ground lies under it, and the carvers' caves are dry above the deep lava. Everything after the fill -- the surface
 * rules, the carvers, the features, the structures and the villages kept out of the rivers -- is the mod's own
 * generator's.
 */
public final class ReliefChunkGenerator extends GeologyChunkGenerator {

    public static final Codec<ReliefChunkGenerator> CODEC = RecordCodecBuilder.create(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource),
            NoiseGeneratorSettings.CODEC.fieldOf("settings").forGetter(ReliefChunkGenerator::generatorSettings)
    ).apply(i, i.stable(ReliefChunkGenerator::new)));

    /** The top of the sea's water: the sea level is the first block over it. */
    private static final int SEA_TOP = ReliefGround.SEA - 1;
    private static final Aquifer.FluidStatus DEEP_LAVA = new Aquifer.FluidStatus(-54, Blocks.LAVA.defaultBlockState());

    private static final LongAdder CHUNKS = new LongAdder(), NANOS = new LongAdder();
    /** The same, never reset (ServerReport reads them). */
    private static final LongAdder ALL_CHUNKS = new LongAdder(), ALL_NANOS = new LongAdder();

    public ReliefChunkGenerator(BiomeSource biomes, Holder<NoiseGeneratorSettings> settings) {
        super(biomes, settings);
        Aquifer.FluidPicker dry = (x, y, z) -> DEEP_LAVA;
        ((NoiseGeneratorFluidAccessor) (Object) this).fts_geology$setGlobalFluidPicker(() -> dry);
    }

    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * Every feature of the chunk, then the sea's water taken back from another mod's blocks standing in it. This world's
     * sea is deeper than vanilla's, and a mod that lays its ore bodies by height, as underground, laid them in the open
     * sea (HBM's oil, AllTheOres' veins): lumps of ore hung in the water with water under them.
     */
    @Override
    public void applyBiomeDecoration(net.minecraft.world.level.WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
        StructureGround.enter(StructureGround.of(structures, chunk.getPos()));
        try {
            super.applyBiomeDecoration(level, chunk, structures);
        } finally {
            StructureGround.leave();
        }
        clearSea(chunk, StructureGround.on() ? builtHere(structures, chunk) : java.util.List.of());
    }

    /**
     * The boxes of every structure's pieces that reach into a chunk, a block wider: another mod's rig, wreck or walkway
     * standing in the sea is meant to be there, and lost every block of its own that had water under it.
     */
    private static java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> builtHere(StructureManager structures,
                                                                                                    ChunkAccess chunk) {
        java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> boxes = new java.util.ArrayList<>();
        if (!chunk.hasAnyStructureReferences()) return boxes;
        for (var start : structures.startsForStructure(chunk.getPos(), s -> true)) {
            for (var piece : start.getPieces()) {
                if (piece.isCloseToChunk(chunk.getPos(), 1)) boxes.add(piece.getBoundingBox().inflatedBy(1));
            }
        }
        return boxes;
    }

    private static final LongAdder SEA_CLEARED = new LongAdder();

    private static void clearSea(ChunkAccess chunk, java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> built) {
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        BlockState water = Blocks.WATER.defaultBlockState();
        net.minecraft.core.BlockPos.MutableBlockPos at = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int t = top(minX + dx, minZ + dz);
                if (t >= SEA_TOP - 1) continue;
                // From a little over the floor up to the top of the sea: only what hangs in the water with the sea under
                // it, not a mod's coral or kelp standing on the floor; up the column, so a lump goes with its lowest block.
                for (int y = t + 3; y <= SEA_TOP; y++) {
                    BlockState s = chunk.getBlockState(at.set(minX + dx, y, minZ + dz));
                    if (s.isAir() || s.is(Blocks.WATER) || s.hasBlockEntity()) continue;
                    String ns = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(s.getBlock()).getNamespace();
                    if (ns.equals("minecraft") || ns.equals(com.jeladastudios.ftsgeology.GeysersMod.MODID)) continue;
                    if (!chunk.getBlockState(at.set(minX + dx, y - 1, minZ + dz)).is(Blocks.WATER)) continue;
                    if (within(built, minX + dx, y, minZ + dz)) continue;
                    chunk.setBlockState(at.set(minX + dx, y, minZ + dz), water, false);
                    SEA_CLEARED.increment();
                }
            }
        }
    }

    private static boolean within(java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox> boxes, int x, int y, int z) {
        for (int i = 0; i < boxes.size(); i++) {
            var b = boxes.get(i);
            if (x >= b.minX() && x <= b.maxX() && z >= b.minZ() && z <= b.maxZ() && y >= b.minY() && y <= b.maxY()) return true;
        }
        return false;
    }

    /** The top block of a column's ground, rivers cut in. */
    public static int top(int x, int z) {
        return (int) Math.floor(level(x, z));
    }

    /** {@link #top} to a fraction of a block: the ground's own height, whose floor is its top block. */
    public static double level(int x, int z) {
        // Asked on the server's thread away from any built tile (another mod's structure locator): the ground at the
        // point, no river asked about (see ServerThreadGround).
        if (ServerThreadGround.atPoint(x, z)) return ServerThreadGround.ground(x, z);
        double g = RiverDensity.cut(x, z, ReliefGround.groundAt(x, z));
        return g + Dunes.over(x, z, g);
    }

    /**
     * The top block of a column under {@code WORLD_SURFACE_WG} as the fill sets it -- the ground, or the sea's water
     * where the ground is under it, or a crack's water (see {@link #fill}) -- as a chunk's {@code getHeight} gives it,
     * a block under the height map's own value. For a column in a chunk not yet filled.
     */
    public static int surfaceWg(int x, int z) {
        int t = top(x, z);
        if (t < SEA_TOP) return SEA_TOP;
        if (ReliefGround.tileAt(x, z).rift()) {
            ReliefGround.Fissure f = ReliefGround.fissureAt(x, z);
            int w = f == null ? Integer.MIN_VALUE
                    : com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                            com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FISSURE_LEVELS)
                    ? ReliefGround.fissureWaterTop(x, z, t) : f.pool() > 0 ? t + f.pool() : Integer.MIN_VALUE;
            if (w > t) return w;
        }
        return t;
    }

    /**
     * The fill, and the surface with it. Vanilla runs every step after the noise -- surface, carvers, features -- one
     * chunk at a time on a single queue for the whole world, so however many threads the machine has, the world
     * generates as fast as one thread gets through those steps; the noise and the biomes are the only steps it runs
     * side by side. The surface rules, which here read and write every block of a column nine hundred blocks tall,
     * were most of that one thread's time. Built here, in the fill's own task, they run side by side too; the surface
     * step itself then has nothing left to do.
     */
    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Executor executor, Blender blender, RandomState random,
                                                        StructureManager structures, ChunkAccess chunk) {
        return CompletableFuture.supplyAsync(Util.wrapThreadWithTaskName("wgen_fill_relief", () -> {
            // The structures' own ground (STRUCTURE_GROUND), held while the chunk is made for the reads over its edge.
            StructureGround stands = StructureGround.of(structures, chunk.getPos());
            StructureGround.enter(stands);
            try {
                return made(chunk, random, structures, stands);
            } catch (Throwable t) {
                // The game names the chunk only for what goes wrong in its own steps, never in one that a step has handed
                // on, as this is: it stopped later, somewhere else, at the chunk that was not finished.
                com.jeladastudios.ftsgeology.util.GenerationFailures.tell("fill", chunk.getPos(), t);
                throw t;
            } finally {
                StructureGround.leave();
            }
        }), Util.backgroundExecutor());
    }

    private ChunkAccess made(ChunkAccess chunk, RandomState random, StructureManager structures, StructureGround stands) {
        int[] top = new int[256], pool = new int[256], dune = new int[256];
        float[] part = new float[256];
        fill(chunk, random, top, part, pool, dune, stands);
        int lowest = Integer.MAX_VALUE;
        for (int t : top) lowest = Math.min(lowest, t);
        net.minecraft.world.level.biome.BiomeManager biomes = surface(chunk, random, structures, lowest - BAND - 1);
        if (biomes != null) {
            sand(chunk, top, dune);
            if (stands != null) stands.halls(chunk, top);
            carve(chunk, random, biomes, top, pool, dune, stands);
            unroof(chunk, top, dune);
            CaveBiomeGround.lay(this, chunk, random);
        }
        boolean geology = geology(chunk);
        drift(chunk, top, part);
        salt(chunk, top, random.sampler());
        shingle(chunk, top, part);
        // The cliffs' scree and the mountains' boulders (SURFACE_SLABS), once the river water is in: it comes with
        // the geology. The slopes' half steps come later, after the trees (GeologySurfaceFeature).
        if (biomes != null && geology && SurfaceSlabs.on()) Scree.lay(chunk, top, SurfaceSlabs.structureIn(chunk));
        // An old volcano's neck and its dikes (DIKES), on the rock the geology chose, from this chunk's own ground.
        VolcanicNecks.lay(chunk, top, structures);
        return chunk;
    }

    /** How deep the sand goes on under a dune's foot, and how much sandstone lies under that before the country's own rock. */
    private static final int FOOT = 2, BOUND = 3;

    /**
     * A dune is sand from its crest to under its foot (DESERT_DUNES). The surface rules lay a desert's few blocks of sand
     * and its sandstone under every column's own top, so inside a dune they lay a skin of sand over a hill of sandstone,
     * which showed wherever the skin was dug or slid. The sandstone lies under the dune, as flat as the ground there. Where
     * a slip face is steep enough for the cliff rule, it bared the country's rock on it, a block here and there: a dune has
     * none, and is sand there too. Soil and what grows on it, at a desert's edge, are left as the rules laid them.
     */
    private static void sand(ChunkAccess chunk, int[] top, int[] dune) {
        net.minecraft.core.BlockPos.MutableBlockPos at = new net.minecraft.core.BlockPos.MutableBlockPos();
        BlockState stone = Blocks.SANDSTONE.defaultBlockState();
        for (int k = 0; k < 256; k++) {
            if (dune[k] <= 0) continue;
            int x = k >> 4, z = k & 15;
            BlockState sand = chunk.getBlockState(at.set(x, top[k], z));
            if (!sand.is(net.minecraft.tags.BlockTags.SAND)) {
                if (sand.is(net.minecraft.tags.BlockTags.DIRT) || !sand.getFluidState().isEmpty()) continue;
                sand = Blocks.SAND.defaultBlockState();
                chunk.setBlockState(at, sand, false);
            }
            int foot = top[k] - dune[k] - FOOT;
            for (int y = top[k] - 1; y > foot; y--) chunk.setBlockState(at.set(x, y, z), sand, false);
            for (int y = foot; y > foot - BOUND; y--) chunk.setBlockState(at.set(x, y, z), stone, false);
        }
    }

    /**
     * Opens a canyon under a dune to the sky (DESERT_DUNES). The canyon is cut at the heights it always was, and where the
     * dune's crest stands over them its sand was left as a roof over the drop, to fall at the first block touched. Nothing
     * but a canyon reaches the last {@link #SAND_ROOF} blocks under a dune's foot and the dune itself (see
     * {@link #sandRoof}), so air anywhere there is one's, and all over it goes. A canyon that stays under that has a roof
     * of ground, as it had without the dune.
     */
    private static void unroof(ChunkAccess chunk, int[] top, int[] dune) {
        net.minecraft.core.BlockPos.MutableBlockPos at = new net.minecraft.core.BlockPos.MutableBlockPos();
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int k = 0; k < 256; k++) {
            if (dune[k] <= 0 || top[k] < SEA_TOP) continue;
            int x = k >> 4, z = k & 15;
            int from = lowestGap(y -> chunk.getBlockState(at.set(x, y, z)).isAir(), top[k] - dune[k] - SAND_ROOF + 1, top[k]);
            for (int y = from; y <= top[k]; y++) {
                if (!chunk.getBlockState(at.set(x, y, z)).isAir()) chunk.setBlockState(at, air, false);
            }
        }
    }

    /** The lowest open height from {@code from} to {@code to}; {@link Integer#MAX_VALUE} where there is none. */
    static int lowestGap(java.util.function.IntPredicate open, int from, int to) {
        for (int y = from; y <= to; y++) if (open.test(y)) return y;
        return Integer.MAX_VALUE;
    }

    @Override
    public void buildSurface(net.minecraft.server.level.WorldGenRegion region, StructureManager structures,
                             RandomState random, ChunkAccess chunk) {
        // Built with the fill.
    }

    /**
     * Where the surface rules stop going down a column on this thread, while one of the relief world's is built; and
     * whether SurfaceFloorMixin asked for it since the chunk's surface started.
     */
    private static final ThreadLocal<int[]> FLOOR = ThreadLocal.withInitial(() -> new int[] {Integer.MIN_VALUE, 0});
    /** Said once: the surface ran without its floor. */
    private static volatile boolean floorMissed;

    /** The lowest block the surface rules are asked about in the chunk being built here; the bottom of the world else. */
    public static int surfaceFloor() {
        int[] held = FLOOR.get();
        held[1] = 1;
        return held[0];
    }

    private net.minecraft.world.level.biome.BiomeManager surface(ChunkAccess chunk, RandomState random, StructureManager structures,
                                                                 int floor) {
        long t0 = System.nanoTime();
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return null;
        var registry = server.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME);
        int cx = chunk.getPos().x, cz = chunk.getPos().z;
        net.minecraft.world.level.biome.Climate.Sampler sampler = random.sampler();
        // The biomes round the chunk as its neighbours will have them: the surface rules blur the biome over a block
        // or two, past the chunk's edge.
        net.minecraft.world.level.biome.BiomeManager biomes = new net.minecraft.world.level.biome.BiomeManager(
                (qx, qy, qz) -> (qx >> 2) == cx && (qz >> 2) == cz ? chunk.getNoiseBiome(qx, qy, qz)
                        : biomeSource.getNoiseBiome(qx, qy, qz, sampler),
                net.minecraft.world.level.biome.BiomeManager.obfuscateSeed(Relief.seed()));
        int[] held = FLOOR.get();
        held[0] = floor;
        held[1] = 0;
        try {
            buildSurface(chunk, new net.minecraft.world.level.levelgen.WorldGenerationContext(this, chunk), random,
                    structures, new ColumnBiomes(biomes, chunk.getPos()), registry, Blender.empty());
        } finally {
            held[0] = Integer.MIN_VALUE;
        }
        // The floor is optional (another mod may have changed the walk down a column): without it the surface is the
        // same, only slower, and a log should say why.
        if (held[1] == 0 && !floorMissed) {
            floorMissed = true;
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("The relief world's surface ran without its floor"
                    + " (SurfaceFloorMixin did not apply; another mod changed SurfaceSystem.buildSurface?):"
                    + " chunks are built as before, but their surface takes longer");
        }
        SURFACE_NANOS.add(System.nanoTime() - t0);
        return biomes;
    }

    /**
     * The biomes as the surface rules see them: each column of the chunk the one at its top, all the way down its band.
     * The rules ask for the biome at every block they look at, and the game's answer blurs each one over its neighbours
     * from scratch: a tenth of the time the fill took. A column's band is the ground under its surface, whose material
     * is the surface's biome's; a cave biome under a hill gave the hillside no sand or snow of its own anyway.
     */
    private static final class ColumnBiomes extends net.minecraft.world.level.biome.BiomeManager {
        private final net.minecraft.world.level.biome.BiomeManager blurred;
        private final int minX, minZ;
        @SuppressWarnings("unchecked")
        private final net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome>[] tops = new net.minecraft.core.Holder[256];

        ColumnBiomes(net.minecraft.world.level.biome.BiomeManager blurred, net.minecraft.world.level.ChunkPos pos) {
            super(blurred::getNoiseBiomeAtQuart, 0L);
            this.blurred = blurred;
            this.minX = pos.getMinBlockX();
            this.minZ = pos.getMinBlockZ();
        }

        @Override
        public net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> getBiome(net.minecraft.core.BlockPos at) {
            int dx = at.getX() - minX, dz = at.getZ() - minZ;
            if ((dx | dz) < 0 || dx > 15 || dz > 15) return blurred.getBiome(at);
            // The surface is asked about first, by the walk down each column.
            net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> b = tops[dx * 16 + dz];
            if (b == null) tops[dx * 16 + dz] = b = blurred.getBiome(at);
            return b;
        }
    }

    @Override
    public void applyCarvers(net.minecraft.server.level.WorldGenRegion region, long seed, RandomState random,
                             net.minecraft.world.level.biome.BiomeManager biomes, StructureManager structures,
                             ChunkAccess chunk, net.minecraft.world.level.levelgen.GenerationStep.Carving step) {
        // Carved with the fill.
    }

    /**
     * The carvers, in the fill's own task. Vanilla's carving step reads its neighbours only for which carvers start
     * in them, by their biome, and writes nothing but the chunk being carved; so it is done here as vanilla does it,
     * the neighbours' biomes asked of the biome source, and leaves the single queue too.
     */
    private void carve(ChunkAccess chunk, RandomState random, net.minecraft.world.level.biome.BiomeManager biomes, int[] top,
                       int[] pool, int[] dune, StructureGround stands) {
        if (!(chunk instanceof net.minecraft.world.level.chunk.ProtoChunk proto)) return;
        long t0 = System.nanoTime();
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return;
        var step = net.minecraft.world.level.levelgen.GenerationStep.Carving.AIR;
        // WHOLE_WATERS: the ceiling beside the water (RavineCover) keeps the open rivers, with no upright edge to it.
        guardRivers(chunk, step, RavineCover.on());
        guardSea(proto, step, top);
        if (stands != null) stands.guard(chunk, proto.getOrCreateCarvingMask(step));
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FISSURE_LEVELS)) guardCracks(proto, step, top, pool);
        net.minecraft.world.level.biome.Climate.Sampler sampler = random.sampler();
        net.minecraft.world.level.biome.BiomeManager carving = biomes.withDifferentSource(
                (x, y, z) -> biomeSource.getNoiseBiome(x, y, z, sampler));
        net.minecraft.world.level.levelgen.WorldgenRandom rnd = new net.minecraft.world.level.levelgen.WorldgenRandom(
                new net.minecraft.world.level.levelgen.LegacyRandomSource(net.minecraft.world.level.levelgen.RandomSupport.generateUniqueSeed()));
        net.minecraft.world.level.levelgen.NoiseChunk noise = chunk.getOrCreateNoiseChunk(c -> {
            throw new IllegalStateException("the surface makes the noise chunk");
        });
        net.minecraft.world.level.levelgen.Aquifer aquifer = noise.aquifer();
        net.minecraft.world.level.levelgen.carver.CarvingContext context = new net.minecraft.world.level.levelgen.carver.CarvingContext(
                this, server.registryAccess(), chunk.getHeightAccessorForGeneration(), noise, random,
                generatorSettings().value().surfaceRule());
        net.minecraft.world.level.chunk.CarvingMask mask = proto.getOrCreateCarvingMask(step);
        // Beside water and houses every carver, a canyon too, keeps under a ceiling (WHOLE_WATERS).
        int[] cover = RavineCover.on() ? RavineCover.of(chunk, top, stands, riversGuarded()) : null;
        int[] sand = sandRoof(chunk, top, dune);
        net.minecraft.world.level.chunk.CarvingMask.Mask nothing = (x, y, z) -> false;
        net.minecraft.world.level.chunk.CarvingMask.Mask open = cover == null ? nothing : roofMask(cover);
        net.minecraft.world.level.chunk.CarvingMask.Mask roof = sand == null ? cover == null ? null : open : roofMask(lower(sand, cover));
        long seed = Relief.seed();
        net.minecraft.world.level.ChunkPos pos = chunk.getPos();
        for (int j = -8; j <= 8; j++) {
            for (int k = -8; k <= 8; k++) {
                net.minecraft.world.level.ChunkPos from = new net.minecraft.world.level.ChunkPos(pos.x + j, pos.z + k);
                var settings = getBiomeGenerationSettings(carverBiome(from, sampler));
                int l = 0;
                for (var holder : settings.getCarvers(step)) {
                    var carver = holder.value();
                    // A canyon cuts the sand's roof as it does any ground; everything else keeps under it.
                    if (roof != null) {
                        mask.setAdditionalMask(carver.worldCarver() instanceof net.minecraft.world.level.levelgen.carver.CanyonWorldCarver
                                ? open : roof);
                    }
                    rnd.setLargeFeatureSeed(seed + (long) l, from.x, from.z);
                    if (carver.isStartChunk(rnd)) carver.carve(context, chunk, carving::getBiome, rnd, aquifer, from, mask);
                    l++;
                }
            }
        }
        if (roof != null) mask.setAdditionalMask(nothing);
        CARVE_NANOS.add(System.nanoTime() - t0);
    }

    private static final LongAdder CARVE_NANOS = new LongAdder();

    /**
     * The biome whose carvers start in a chunk: vanilla's, the one at the chunk's corner at the height of nought.
     * Alex's Caves' biomes have no carvers of their own; in vanilla's world their caves are its noise's, which go on
     * through them, but the relief world has no caves but the carvers' (MOD_CAVE_BIOMES). Where one of those biomes
     * lay at nought, no carver started in the chunk, and a cave biome found by its name came out solid rock: the
     * carvers there are the ones of the ground's biome over it instead, and its caves are then laid with that mod's
     * own ground ({@link CaveBiomeGround}).
     */
    private net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> carverBiome(net.minecraft.world.level.ChunkPos from,
            net.minecraft.world.level.biome.Climate.Sampler sampler) {
        int qx = net.minecraft.core.QuartPos.fromBlock(from.getMinBlockX()), qz = net.minecraft.core.QuartPos.fromBlock(from.getMinBlockZ());
        var at = biomeSource.getNoiseBiome(qx, 0, qz, sampler);
        if (!com.jeladastudios.ftsgeology.compat.AlexsCavesBiomes.isCave(at)) return at;
        var over = biomeSource.getNoiseBiome(qx, net.minecraft.core.QuartPos.fromBlock(top(from.getMinBlockX(), from.getMinBlockZ())),
                qz, sampler);
        return com.jeladastudios.ftsgeology.compat.AlexsCavesBiomes.isCave(over) ? at : over;
    }

    /** How far under the sea's floor the carvers are kept off, in blocks. */
    private static final int SEA_ROOF = 8;

    /**
     * Keeps the carvers out of the sea and the rock just under its floor. They take water as theirs to carve, and with
     * no aquifer to fill what they cut, they cut it to air: bubbles and tunnels of air hung in the sea, a third of the
     * sea's columns had some, and where a cave opened the floor, rings and spires stood in the water.
     */
    private static void guardSea(net.minecraft.world.level.chunk.ProtoChunk chunk,
                                 net.minecraft.world.level.levelgen.GenerationStep.Carving step, int[] top) {
        net.minecraft.world.level.chunk.CarvingMask mask = chunk.getOrCreateCarvingMask(step);
        int bottom = chunk.getMinBuildHeight();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int t = top[dx * 16 + dz];
                if (t >= SEA_TOP) continue;
                for (int y = Math.max(bottom, t - SEA_ROOF); y <= SEA_TOP; y++) mask.set(dx, y, dz);
            }
        }
    }

    /** How many blocks of a dry sand surface the cave carver leaves whole over its tunnels (SAND_ROOFS). */
    public static final int SAND_ROOF = 6;

    /**
     * The blocks the caves are kept out of under dry sand (SAND_ROOFS): the top {@link #SAND_ROOF} of every column whose
     * surface is sand, and the whole of a dune over them. Asked by the mask on top of what it holds, so that a canyon, which is let through, is not kept out by
     * it too. Null where the chunk has no such column.
     */
    private static int[] sandRoof(ChunkAccess chunk, int[] top, int[] dune) {
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SAND_ROOFS)) return null;
        int[] from = new int[256];
        boolean any = false;
        net.minecraft.core.BlockPos.MutableBlockPos at = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int k = 0; k < 256; k++) {
            from[k] = Integer.MAX_VALUE;
            if (top[k] < SEA_TOP || !chunk.getBlockState(at.set(k >> 4, top[k], k & 15)).is(net.minecraft.tags.BlockTags.SAND)) continue;
            from[k] = top[k] - dune[k] - SAND_ROOF + 1;
            // The roof ends on something firm: loose sand over a cave falls in at the first block touched.
            for (int n = 0; n < SAND_ROOF && chunk.getBlockState(at.set(k >> 4, from[k], k & 15)).is(net.minecraft.tags.BlockTags.SAND); n++) from[k]--;
            any = true;
        }
        return any ? from : null;
    }

    /** The lower of two chunks' roofs, column by column; the first where there is no second. */
    static int[] lower(int[] a, int[] b) {
        if (b == null) return a;
        int[] out = new int[256];
        for (int k = 0; k < 256; k++) out[k] = Math.min(a[k], b[k]);
        return out;
    }

    /** The mask that keeps a carver out of each column from the height {@code from} gives it up; indexed as the fill's tops are. */
    static net.minecraft.world.level.chunk.CarvingMask.Mask roofMask(int[] from) {
        return (x, y, z) -> y >= from[(x & 15) * 16 + (z & 15)];
    }

    /**
     * The same for the water standing in a rift's crack (FISSURE_LEVELS): a cave cut under it took the crack's floor
     * and left the water hanging over air, three blocks of it over a three-block gap (the long world's seed, round 194).
     */
    private static void guardCracks(net.minecraft.world.level.chunk.ProtoChunk chunk,
                                    net.minecraft.world.level.levelgen.GenerationStep.Carving step, int[] top, int[] pool) {
        net.minecraft.world.level.chunk.CarvingMask mask = chunk.getOrCreateCarvingMask(step);
        int bottom = chunk.getMinBuildHeight();
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        // The water's own columns and the rock beside them: a cave cut in the wall at the water's height let it out
        // as surely as one under it. The water just over the chunk's edge is asked about, its wall being this chunk's.
        for (int dx = -1; dx <= 16; dx++) {
            for (int dz = -1; dz <= 16; dz++) {
                boolean in = dx >= 0 && dx < 16 && dz >= 0 && dz < 16;
                if (!in && (dx < 0 || dx > 15) && (dz < 0 || dz > 15)) continue;
                int t, w;
                if (in) {
                    t = top[dx * 16 + dz];
                    w = pool[dx * 16 + dz];
                } else {
                    int x = minX + dx, z = minZ + dz;
                    if (!ReliefGround.tileAt(x, z).rift() || ReliefGround.fissureAt(x, z) == null) continue;
                    t = (int) Math.floor(RiverDensity.cut(x, z, ReliefGround.groundAt(x, z)));
                    w = ReliefGround.fissureWaterTop(x, z, t);
                }
                if (w <= t) continue;
                int lo = Math.max(bottom, t - SEA_ROOF);
                guard(mask, dx, dz, lo, w);
                guard(mask, dx + 1, dz, lo, w);
                guard(mask, dx - 1, dz, lo, w);
                guard(mask, dx, dz + 1, lo, w);
                guard(mask, dx, dz - 1, lo, w);
            }
        }
    }

    private static void guard(net.minecraft.world.level.chunk.CarvingMask mask, int dx, int dz, int lo, int hi) {
        if (dx < 0 || dx > 15 || dz < 0 || dz > 15) return;
        for (int y = lo; y <= hi; y++) mask.set(dx, y, dz);
    }

    private static final LongAdder SURFACE_NANOS = new LongAdder();

    /**
     * How far under a column's surface the surface rules still decide what the block is. Under it nothing in the
     * rules reads where the surface is: the blocks there are the bedrock floor, the deep rock of the lithology rule
     * and vanilla's deepslate, in that order, and they are laid with the fill.
     */
    private static final int BAND = 24;

    /** The deep rock of one chunk: the rules under the surface band, as the surface rule's sequence orders them. */
    private static final class Deep {
        private final net.minecraft.world.level.levelgen.PositionalRandomFactory bedrock, deepslate;
        private final BlockState stone;
        private final boolean lithology;
        private final long seed;
        private final int minX, minZ;
        private final int[] top;
        private final com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Column[] columns =
                new com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Column[256];
        /** Each column's top of the magma under Yellowstone's caldera (ReliefYellowstone.magmaTop), read once. */
        private final int[] magma = new int[256];
        private final boolean yellowstone;
        /**
         * Whether the rock over that magma is the caldera's own (CalderaRock, CALDERA_CAVES), and each column's upflow
         * strength for it, read once; a float so that two sections laying the column side by side never see half of one.
         */
        private final boolean aureole;
        private final float[] upflow = new float[256];
        /** The magma conduits that reach this chunk (ReliefMagma), nearly always none. */
        private final ReliefMagma.Conduit[] conduits;

        Deep(RandomState random, BlockState stone, int minX, int minZ, int[] top) {
            bedrock = random.getOrCreateRandomFactory(new net.minecraft.resources.ResourceLocation("bedrock_floor"));
            deepslate = random.getOrCreateRandomFactory(new net.minecraft.resources.ResourceLocation("deepslate"));
            this.stone = stone;
            this.lithology = com.jeladastudios.ftsgeology.config.GeyserConfig.LITHOLOGY.get();
            this.seed = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed();
            this.minX = minX;
            this.minZ = minZ;
            this.top = top;
            java.util.Arrays.fill(magma, Integer.MAX_VALUE);
            // Only a chunk that may lie over the magma under Yellowstone's caldera asks after it.
            double[] l = ReliefYellowstone.enabled() ? ReliefYellowstone.local(minX + 8, minZ + 8) : null;
            this.yellowstone = l != null && l[2] < 0.9;
            this.aureole = yellowstone && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                    com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CALDERA_CAVES);
            java.util.Arrays.fill(upflow, Float.NaN);
            this.conduits = l != null && l[2] < 1.6 ? ReliefMagma.near(minX, minZ) : new ReliefMagma.Conduit[0];
        }

        /** Whether anything but plain stone can lie deep in the chunk. */
        boolean rock() {
            return lithology || yellowstone || conduits.length > 0;
        }

        BlockState at(int k, int y, com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Cursor cur) {
            int x = minX + (k >> 4), z = minZ + (k & 15);
            if (y < -59 && (y <= -64 || bedrock.at(x, y, z).nextFloat() < (-59 - y) / 5.0)) return BEDROCK;
            // The magma under Yellowstone's caldera, on the world's floor.
            if (yellowstone && y < -40) {
                if (magma[k] == Integer.MAX_VALUE) magma[k] = ReliefYellowstone.magmaTop(x, z);
                if (y <= magma[k]) return ReliefYellowstone.magmaAt(x, y, z);
            }
            // And where it rises from it, in winding conduits towards the basins and the ring's vents.
            if (conduits.length > 0) {
                BlockState c = ReliefMagma.at(conduits, x, y, z, top[k]);
                if (c != null) return c;
            }
            // The rock the lens has baked and bleached over it, and the upflow zones that climb from it to the hot
            // ground: before the country's own sequence, which knows nothing of either.
            if (aureole) {
                if (magma[k] == Integer.MAX_VALUE) magma[k] = ReliefYellowstone.magmaTop(x, z);
                float up = upflow[k];
                if (up != up) upflow[k] = up = (float) CalderaRock.upflowAt(x, z);
                int gap = magma[k] == Integer.MIN_VALUE ? Integer.MAX_VALUE : y - magma[k];
                BlockState r = CalderaRock.at(x, y, z, gap, up);
                if (r != null) return r;
            }
            if (lithology) {
                var c = columns[k];
                if (c == null) {
                    c = com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.column(seed,
                            com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params(), x, z);
                    columns[k] = c;
                }
                BlockState r = com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule.deep(seed, c, x, y, z, top[k], cur);
                if (r != null) return r;
            }
            if (y < 8 && (y <= 0 || deepslate.at(x, y, z).nextFloat() < (8 - y) / 8.0)) return DEEPSLATE;
            return stone;
        }
    }

    private static final BlockState BEDROCK = Blocks.BEDROCK.defaultBlockState();
    private static final BlockState DEEPSLATE = Blocks.DEEPSLATE.defaultBlockState()
            .setValue(net.minecraft.world.level.block.RotatedPillarBlock.AXIS, net.minecraft.core.Direction.Axis.Y);

    /**
     * @param pool filled with the level the water or lava standing in the bottom of a rift's fissure stands up to,
     *             where there is any, {@link Integer#MIN_VALUE} elsewhere
     * @param dune filled with how many blocks of the column are a dune's, over the ground's own top
     * @param stands the ground the structures round the chunk ask for, null where there are none
     */
    private ChunkAccess fill(ChunkAccess chunk, RandomState random, int[] top, float[] part, int[] pool, int[] dune,
                             StructureGround stands) {
        long t0 = System.nanoTime();
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        int minY = chunk.getMinBuildHeight(), maxY = chunk.getMaxBuildHeight() - 1;
        int lowest = Integer.MAX_VALUE, highest = Integer.MIN_VALUE;
        boolean[] lava = new boolean[256];
        int changed = 0;
        long fitNanos = 0;
        boolean rift = ReliefGround.tileAt(minX, minZ).rift();
        boolean levels = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FISSURE_LEVELS);
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int k = dx * 16 + dz;
                double g = RiverDensity.cut(minX + dx, minZ + dz, ReliefGround.groundAt(minX + dx, minZ + dz));
                double bare = Math.floor(g);
                g += Dunes.over(minX + dx, minZ + dz, g);
                if (stands != null) {
                    long s0 = System.nanoTime();
                    double fitted = stands.fit(minX + dx, minZ + dz, g);
                    if (fitted != g) {
                        // A dune cut into is a dune still, down to where its foot was; a bank by a house is none.
                        if (Math.floor(g) <= bare) bare = Math.floor(fitted);
                        g = fitted;
                        changed++;
                    }
                    fitNanos += System.nanoTime() - s0;
                }
                dune[k] = Math.max(0, (int) (Math.floor(g) - bare));
                int t = Math.max(minY, Math.min(maxY, (int) Math.floor(g)));
                part[k] = (float) (g - Math.floor(g));
                top[k] = t;
                pool[k] = Integer.MIN_VALUE;
                if (rift) {
                    ReliefGround.Fissure f = ReliefGround.fissureAt(minX + dx, minZ + dz);
                    // One level across the crack (FISSURE_LEVELS); before, each column's water stood on its own floor.
                    int w = f == null ? Integer.MIN_VALUE : levels ? ReliefGround.fissureWaterTop(minX + dx, minZ + dz, t)
                            : f.pool() > 0 ? t + f.pool() : Integer.MIN_VALUE;
                    if (w > t && w <= maxY) {
                        pool[k] = w;
                        lava[k] = f.lava();
                    }
                }
                lowest = Math.min(lowest, t);
                highest = Math.max(highest, Math.max(Math.max(t, SEA_TOP), pool[k]));
            }
        }
        if (stands != null) StructureGround.count(changed, fitNanos);
        NoiseGeneratorSettings s = generatorSettings().value();
        BlockState stone = s.defaultBlock(), water = s.defaultFluid();
        BlockState lavaState = Blocks.LAVA.defaultBlockState();
        Deep deep = new Deep(random, stone, minX, minZ, top);
        LevelChunkSection[] sections = chunk.getSections();
        int low = lowest, high = highest;
        // A section at a time, side by side: each is its own container, and the deep rock in them was most of the
        // fill. The fill is one task a chunk, and a chunk waits on it to go on; the machine had cores to spare.
        java.util.stream.IntStream.range(0, sections.length).parallel().forEach(i -> {
            int y0 = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
            if (y0 > high) return;
            LevelChunkSection section = sections[i];
            if (y0 + 15 < low - BAND && !deep.rock()) {
                // Wholly under the ground, and no rock to lay in it: one block state for the whole section.
                sections[i] = new LevelChunkSection(
                        new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, stone, PalettedContainer.Strategy.SECTION_STATES),
                        section.getBiomes());
                return;
            }
            // Set without the section's counts kept block by block, and counted once at the end.
            PalettedContainer<BlockState> states = section.getStates();
            // Each column's rock read from the bottom up, its noises kept between blocks: the section's own, as the
            // sections are laid side by side.
            var cur = deep.rock() ? new com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Cursor() : null;
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    int k = dx * 16 + dz;
                    int t = top[k], band = t - BAND, pl = pool[k];
                    int end = Math.min(y0 + 15, Math.max(Math.max(t, SEA_TOP), pl));
                    for (int y = y0; y <= end; y++) {
                        BlockState b = y > t ? (y <= SEA_TOP ? water : lava[k] ? lavaState : water)
                                : y >= band ? stone : deep.at(k, y, cur);
                        states.getAndSetUnchecked(dx, y - y0, dz, b);
                    }
                }
            }
            section.recalcBlockCounts();
        });
        Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap surface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int t = top[dx * 16 + dz], pl = pool[dx * 16 + dz];
                floor.update(dx, t, dz, stone);
                if (t < SEA_TOP) surface.update(dx, SEA_TOP, dz, water);
                else if (pl > t) surface.update(dx, pl, dz, water);
                else surface.update(dx, t, dz, stone);
            }
        }
        long took = System.nanoTime() - t0;
        NANOS.add(took);
        CHUNKS.increment();
        ALL_NANOS.add(took);
        ALL_CHUNKS.increment();
        if (CHUNKS.sum() % 5000 == 0) com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("Relief: {}", summary());
        return chunk;
    }

    /**
     * The mod's own underground work -- ore bodies, river water, lava tubes, karst -- done here, in the fill's own task,
     * rather than in the feature step: the feature step runs one chunk at a time for the whole world, and this work was
     * a fifth of its time. The chunk is a region of its own here ({@link FillRegion}); the feature does nothing for a
     * chunk done this way, and does it all for one this could not do.
     */
    private boolean geology(ChunkAccess chunk) {
        long t0 = System.nanoTime();
        if (!com.jeladastudios.ftsgeology.config.GeyserConfig.GEOLOGY_AT_GENERATION.get()) return false;
        var server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) return false;
        net.minecraft.server.level.ServerLevel level = server.overworld();
        if (level == null || level.getChunkSource().getGenerator() != this) return false;
        NoiseGeneratorSettings s = generatorSettings().value();
        com.jeladastudios.ftsgeology.worldgen.GeologyFeature.generate(
                new FillRegion(level, chunk, s.defaultBlock(), s.defaultFluid()), chunk.getPos());
        GEOLOGY_NANOS.add(System.nanoTime() - t0);
        return true;
    }

    private static final LongAdder GEOLOGY_NANOS = new LongAdder();

    /**
     * Snow lying on snow as deep as the ground's own height reaches into the block over it: the ground is worked out to
     * a fraction of a block, and a snowfield laid in whole blocks came out a staircase down every slope. A layer is
     * an eighth of a block, as the game's own snow is.
     */
    private static void drift(ChunkAccess chunk, int[] top, float[] part) {
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        int maxY = chunk.getMaxBuildHeight() - 1;
        net.minecraft.core.BlockPos.MutableBlockPos at = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int k = dx * 16 + dz, layers = (int) (part[k] * 8);
                if (layers < 1 || top[k] >= maxY) continue;
                at.set(minX + dx, top[k], minZ + dz);
                if (!chunk.getBlockState(at).is(Blocks.SNOW_BLOCK)) continue;
                at.setY(top[k] + 1);
                if (!chunk.getBlockState(at).isAir()) continue;
                chunk.setBlockState(at, Blocks.SNOW.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS, layers), false);
            }
        }
    }

    /**
     * Salt on a closed basin's playa ({@link Relief#salty}): its floor up to a block or two over the level it was filled
     * to, and the bed of the shallow lake standing on it, crusted white where the country is dry enough for the salt to
     * stay. Wetter, a closed basin's floor stays mud and grass, and since DRY_SALT so does one in a biome that is no dry
     * country's ({@link SaltPans}): the climate alone took a mangrove swamp for a desert.
     */
    private void salt(ChunkAccess chunk, int[] top, net.minecraft.world.level.biome.Climate.Sampler sampler) {
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        // Nearly every chunk lies in no closed basin: asked at its corners and middle first.
        boolean any = false;
        for (int[] p : new int[][] {{0, 0}, {15, 0}, {0, 15}, {15, 15}, {8, 8}}) {
            if (!Double.isNaN(ReliefBasins.playaAt(minX + p[0], minZ + p[1]))) {
                any = true;
                break;
            }
        }
        if (!any) return;
        boolean byBiome = SaltPans.byBiome();
        BlockState salt = com.jeladastudios.ftsgeology.registry.ModBlocks.SALT_CRUST.get().defaultBlockState();
        net.minecraft.core.BlockPos.MutableBlockPos at = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = minX + dx, z = minZ + dz, t = top[dx * 16 + dz];
                if (!Relief.salty(x, z, t)) continue;
                if (byBiome && !SaltPans.allowed(chunk.getNoiseBiome(x >> 2, t >> 2, z >> 2), getBiomeSource(), sampler, x, t, z)) continue;
                at.set(x, t, z);
                BlockState ground = chunk.getBlockState(at);
                if (ground.isAir() || !ground.getFluidState().isEmpty()) continue;
                at.setY(t + 1);
                BlockState over = chunk.getBlockState(at);
                if (!over.isAir() && !over.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) continue;
                at.setY(t);
                chunk.setBlockState(at, salt, false);
            }
        }
    }

    /**
     * Shingle on a wide beach's sand near the water ({@link Beaches#shingle}): the top block of it gravel, in
     * patches. Only a beach's own sand is taken.
     */
    private static void shingle(ChunkAccess chunk, int[] top, float[] part) {
        if (!Beaches.on()) return;
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        net.minecraft.core.BlockPos.MutableBlockPos at = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = minX + dx, z = minZ + dz, t = top[dx * 16 + dz];
                if (!Beaches.shingle(x, z, t + part[dx * 16 + dz])) continue;
                if (!chunk.getBlockState(at.set(x, t, z)).is(Blocks.SAND)) continue;
                if (!com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.beach(chunk.getNoiseBiome(x >> 2, t >> 2, z >> 2))) continue;
                chunk.setBlockState(at, Blocks.GRAVEL.defaultBlockState(), false);
            }
        }
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        int t = Math.max(level.getMinBuildHeight(), Math.min(level.getMaxBuildHeight() - 1, top(x, z)));
        boolean fluidCounts = type == Heightmap.Types.WORLD_SURFACE || type == Heightmap.Types.WORLD_SURFACE_WG
                || type == Heightmap.Types.MOTION_BLOCKING || type == Heightmap.Types.MOTION_BLOCKING_NO_LEAVES;
        return (fluidCounts ? Math.max(t, SEA_TOP) : t) + 1;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        int min = level.getMinBuildHeight(), height = level.getHeight();
        int t = top(x, z);
        BlockState[] states = new BlockState[height];
        NoiseGeneratorSettings s = generatorSettings().value();
        Arrays.fill(states, Blocks.AIR.defaultBlockState());
        for (int i = 0; i < height; i++) {
            int y = min + i;
            if (y <= t) states[i] = s.defaultBlock();
            else if (y <= SEA_TOP) states[i] = s.defaultFluid();
            else break;
        }
        return new NoiseColumn(min, states);
    }

    /** The same, and the counts started again: what the chunks made since the last asking cost (/geology debug cost). */
    public static String summaryAndReset() {
        // Alex's Caves' ground in its biomes, where any was laid (MOD_CAVE_BIOMES): told after the rest.
        String s = summary() + CaveBiomeGround.summaryAndReset() + SurfaceSlabs.summaryAndReset() + com.jeladastudios.ftsgeology.worldgen.tree.BigTrees.summaryAndReset() + com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor.summaryAndReset() + com.jeladastudios.ftsgeology.worldgen.plants.WildPlants.summaryAndReset() + "; " + Scree.summaryAndReset()
                + VolcanicNecks.summaryAndReset() + StructureGround.summaryAndReset();
        CHUNKS.reset();
        NANOS.reset();
        SURFACE_NANOS.reset();
        CARVE_NANOS.reset();
        GEOLOGY_NANOS.reset();
        return s;
    }

    /** Relief chunks filled since the game started, and the time spent filling them, ns: read only (ServerReport). */
    public static long chunksMade() {
        return ALL_CHUNKS.sum();
    }

    public static long fillNanos() {
        return ALL_NANOS.sum();
    }

    public static String summary() {
        long n = CHUNKS.sum();
        return String.format(java.util.Locale.ROOT, "%d relief chunks filled, %.2f ms each, surface %.2f ms, carvers %.2f ms, geology %.2f ms; %s", n,
                n == 0 ? 0.0 : NANOS.sum() / 1e6 / n, n == 0 ? 0.0 : SURFACE_NANOS.sum() / 1e6 / n,
                n == 0 ? 0.0 : CARVE_NANOS.sum() / 1e6 / n, n == 0 ? 0.0 : GEOLOGY_NANOS.sum() / 1e6 / n, ReliefGround.summary());
    }
}
