// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.StructureTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/**
 * The noise generator, with one thing added: a village does not stand in a river, and from worlds made with
 * {@link WorldgenRevision#RIVER_STRUCTURES} on, no other structure built on the surface does either.
 *
 * <p>A village is laid out before the river water goes in, from pieces that know nothing of the channel under them,
 * so houses and paths ended up in the middle of a river. Here, once a village has been laid out, every piece of it
 * that touches a channel or a lake is taken away before anything is built; where the piece it grows from -- the
 * square in the middle -- is itself in the water, there is no village at all. Only the mod's own world types use
 * this generator, and only worlds made after it: a world keeps the generator it was made with.</p>
 */
public class GeologyChunkGenerator extends NoiseBasedChunkGenerator {

    public static final Codec<GeologyChunkGenerator> CODEC = RecordCodecBuilder.create(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(g -> g.biomeSource),
            NoiseGeneratorSettings.CODEC.fieldOf("settings").forGetter(NoiseBasedChunkGenerator::generatorSettings)
    ).apply(i, i.stable(GeologyChunkGenerator::new)));

    /** How far from a piece the water may come, in blocks: a path along a bank is fine, one on it is not. */
    private static final int MARGIN = 2;
    /** Blocks between the columns a piece is checked at. */
    private static final int STEP = 4;
    /** Ground under this lies under the sea's water: the ocean fills to the block under sea level. */
    private static final double SEA_DRY = 62.0;

    private static final LongAdder VILLAGES = new LongAdder(), PIECES = new LongAdder(), DROPPED = new LongAdder(),
            GONE = new LongAdder();

    public GeologyChunkGenerator(BiomeSource biomes, Holder<NoiseGeneratorSettings> settings) {
        super(biomes, settings);
    }

    @Override
    protected Codec<? extends ChunkGenerator> codec() {
        return CODEC;
    }

    /**
     * The animals a new chunk is made with, as the game's own generator places them, but chosen by the biome on the
     * ground rather than the biome at the top of the world.
     *
     * <p>The game reads the biome for this one block under the build limit. In the mod's tall worlds the biome source
     * belts the land by height, and that high up every column is the snowfield, whose only animal is the goat: a
     * new relief world was made with goats on the lowland grass and almost no sheep, cows, pigs or chickens, which
     * came only slowly afterwards from the game's natural spawning. Here the biome is read just over the chunk
     * corner's ground, never under sea level. The ground is the generator's own, before caves and ravines cut it: the
     * chunk's heightmap follows the carvers down, and read on the floor of a ravine the biome could be a cave's, with
     * no animals at all; a chunk saved half made has lost that heightmap too, and would build it again from its
     * treetops. Everything else is the game's: the same switch, the same seed, the same spawner. No block changes,
     * so a world opened with this generates the same ground as before.</p>
     */
    @Override
    public void spawnOriginalMobs(net.minecraft.server.level.WorldGenRegion region) {
        if (generatorSettings().value().disableMobGeneration()) return;
        net.minecraft.world.level.ChunkPos chunk = region.getCenter();
        int x = chunk.getMinBlockX(), z = chunk.getMinBlockZ();
        // The first open block over the ground, as the generator makes it.
        int ground = getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, region,
                region.getLevel().getChunkSource().randomState());
        int y = Math.max(getSeaLevel(), Math.min(region.getMaxBuildHeight() - 1, ground + 1));
        Holder<net.minecraft.world.level.biome.Biome> biome = region.getBiome(chunk.getWorldPosition().atY(y));
        net.minecraft.world.level.levelgen.WorldgenRandom random = new net.minecraft.world.level.levelgen.WorldgenRandom(
                new net.minecraft.world.level.levelgen.LegacyRandomSource(
                        net.minecraft.world.level.levelgen.RandomSupport.generateUniqueSeed()));
        random.setDecorationSeed(region.getSeed(), x, z);
        net.minecraft.world.level.NaturalSpawner.spawnMobsForChunkGeneration(region, biome, chunk, random);
    }

    /**
     * Set up as the world opens, before a chunk or a biome is asked for: the river network is handed this generator
     * here, to read the sea off the terrain ({@link RawGround#wet}).
     */
    @Override
    public ChunkGeneratorStructureState createState(net.minecraft.core.HolderLookup<net.minecraft.world.level.levelgen.structure.StructureSet> sets,
                                                     net.minecraft.world.level.levelgen.RandomState state, long seed) {
        RawGround.bindTerrain(this, state);
        return super.createState(sets, state, seed);
    }

    /** How deep under a river's bed, and how far out past its edge, the carvers are kept off. */
    private static final int GUARD_UNDER = 12, GUARD_SIDE = 3;

    /**
     * Keeps the carvers out from under the rivers. A canyon carver cut across a river's channel left the water laid
     * over it with nothing under it: the river stopped at the canyon's lip on one side and started again on the other,
     * with water hanging down the wall between. Each column in or just beside a channel or a lake is marked as already
     * carved from a little under its bed to over its water, so a carver passing through leaves it standing; a canyon
     * meets the river as a bridge of rock under it, and a cave passes deeper. In a world made since RIVER_BANKS the
     * columns of a river's dry bank, lowered toward the water, are kept the same way out to the bank's end.
     */
    @Override
    public void applyCarvers(net.minecraft.server.level.WorldGenRegion region, long seed,
                             net.minecraft.world.level.levelgen.RandomState random,
                             net.minecraft.world.level.biome.BiomeManager biomes, StructureManager structures,
                             ChunkAccess chunk, net.minecraft.world.level.levelgen.GenerationStep.Carving step) {
        guardRivers(chunk, step);
        super.applyCarvers(region, seed, random, biomes, structures, chunk, step);
    }

    /** Whether the world has rivers of the mod's own for the carvers to keep off. */
    protected static boolean riversGuarded() {
        return RiverNetwork.ready() && com.jeladastudios.ftsgeology.config.GeyserConfig.RIVERS.get()
                && !com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active();
    }

    /** Marks a chunk's channel and lake columns as carved already, so no carver cuts under a river. */
    protected static void guardRivers(ChunkAccess chunk, net.minecraft.world.level.levelgen.GenerationStep.Carving step) {
        guardRivers(chunk, step, false);
    }

    /** The same for the rivers that run under the ground alone ({@code sunk}), where the open ones are kept another way. */
    protected static void guardRivers(ChunkAccess chunk, net.minecraft.world.level.levelgen.GenerationStep.Carving step, boolean sunk) {
        if (chunk instanceof net.minecraft.world.level.chunk.ProtoChunk proto && riversGuarded()) {
            net.minecraft.world.level.chunk.CarvingMask mask = proto.getOrCreateCarvingMask(step);
            int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
            int bottom = chunk.getMinBuildHeight(), top = chunk.getMaxBuildHeight() - 1;
            double side = GUARD_SIDE * RiverNetwork.horizontal();
            int under = (int) Math.round(GUARD_UNDER * RiverNetwork.horizontal());
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    RiverNetwork.At a = RiverNetwork.at(minX + dx, minZ + dz);
                    if (sunk && !a.sunk()) continue;
                    // The banks of a bend left behind (OXBOWS) as well as its bed: a ravine beside it would let it run out.
                    int left = RiverNetwork.oxbowWater(minX + dx, minZ + dz);
                    if (left != Integer.MIN_VALUE) {
                        for (int y = Math.max(bottom, left - 3 - under); y <= Math.min(top, left + 2 * under); y++) mask.set(dx, y, dz);
                    }
                    if (a.distance() == Double.MAX_VALUE) continue;
                    // A river's dry bank (RIVER_BANKS) is lowered toward the water: the carvers keep off it too.
                    if (!a.lake() && a.distance() > a.halfWidth() + side && a.bank() == null) continue;
                    int from = Math.max(bottom, (int) Math.floor(a.bed()) - under);
                    int to = Math.min(top, (int) Math.ceil(a.water()) + 2 * under);
                    for (int y = from; y <= to; y++) mask.set(dx, y, dz);
                    GUARDED.increment();
                }
            }
        }
    }

    private static final LongAdder GUARDED = new LongAdder();

    /**
     * Every feature of the chunk, then the channels taken back from another mod's water ({@code RiverWater.reclaim}):
     * Streams Reflowing lays its own water in the rivers at the last step, after the river's water is in.
     */
    @Override
    public void applyBiomeDecoration(net.minecraft.world.level.WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
        super.applyBiomeDecoration(level, chunk, structures);
        try {
            com.jeladastudios.ftsgeology.worldgen.RiverWater.reclaim(level, chunk.getPos());
            // Again once every feature is in: another mod's surface decoration can come after the mod's own last step
            // (Burnt's sulphur, laid in lines across the rivers on their water).
            com.jeladastudios.ftsgeology.worldgen.RiverWater.clearReeds(level, chunk.getPos());
        } catch (RuntimeException e) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("Taking the rivers back failed for chunk {}: {}", chunk.getPos(), e.toString());
        }
    }

    @Override
    public void createStructures(RegistryAccess registries, ChunkGeneratorStructureState state,
                                 StructureManager structures, ChunkAccess chunk, StructureTemplateManager templates) {
        super.createStructures(registries, state, structures, chunk, templates);
        Registry<Structure> all = registries.registryOrThrow(Registries.STRUCTURE);
        // Nor a structure that belongs under the ground standing on the sea floor (SEA_STRUCTURES).
        if (WorldgenRevision.has(WorldgenRevision.SEA_STRUCTURES)) keepUnderGround(all, chunk);
        // Nor a sea's ruin where the sea is too shallow to cover it (WHOLE_WATERS).
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && WorldgenRevision.has(WorldgenRevision.WHOLE_WATERS)) {
            keepRuinsCovered(all, chunk);
        }
        // Nor one standing on an old volcano's neck or its scree (DIKES): the ground's own function knows nothing of it.
        if (com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.on()) {
            for (Map.Entry<Structure, StructureStart> e : new ArrayList<>(chunk.getAllStarts().entrySet())) {
                if (e.getValue().isValid()
                        && com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.onNeck(e.getValue().getBoundingBox())) {
                    chunk.setStartForStructure(e.getKey(), StructureStart.INVALID_START);
                }
            }
        }
        if (!RiverNetwork.ready()) return;
        for (Map.Entry<Structure, StructureStart> e : new ArrayList<>(chunk.getAllStarts().entrySet())) {
            Structure structure = e.getKey();
            StructureStart start = e.getValue();
            if (!start.isValid()) continue;
            Holder<Structure> holder = all.wrapAsHolder(structure);
            // Another mod's village on the sea, named in the tag by a pack: a settlement, and at home in the water.
            if (holder.is(KEEPS_TO_WATER)) continue;
            if (!settlement(holder)) {
                // Nor a ruin, a temple or a hut in a river (RIVER_STRUCTURES).
                if (keptFromWater(holder)) {
                    OTHERS.increment();
                    if (inWater(start)) {
                        chunk.setStartForStructure(structure, StructureStart.INVALID_START);
                        OTHERS_GONE.increment();
                        tellOther(holder, start);
                    }
                }
                continue;
            }
            List<StructurePiece> pieces = start.getPieces();
            if (pieces.isEmpty()) continue;
            VILLAGES.increment();
            if (wet(pieces.get(0).getBoundingBox())) {
                chunk.setStartForStructure(structure, StructureStart.INVALID_START);
                GONE.increment();
                tell(start, pieces.size(), pieces.size(), true);
                continue;
            }
            List<StructurePiece> keep = new ArrayList<>(pieces.size());
            for (StructurePiece piece : pieces) {
                PIECES.increment();
                if (wet(piece.getBoundingBox())) DROPPED.increment();
                else keep.add(piece);
            }
            if (keep.size() != pieces.size()) {
                chunk.setStartForStructure(structure, new StructureStart(structure, start.getChunkPos(),
                        start.getReferences(), new PiecesContainer(keep)));
                tell(start, pieces.size() - keep.size(), pieces.size(), false);
            }
        }
    }

    /**
     * Whether a structure is a settlement laid out over the ground: a village, or anything built the way a village is --
     * pieces joined on the surface, the ground banked up under them -- as an outpost or another mod's walled town is,
     * which the village tag does not name.
     */
    static boolean settlement(Holder<Structure> holder) {
        if (holder.is(StructureTags.VILLAGE)) return true;
        if (holder.unwrapKey().map(k -> k.location().getPath().contains("village")).orElse(false)) return true;
        Structure s = holder.value();
        return s.type() == StructureType.JIGSAW && s.step() == GenerationStep.Decoration.SURFACE_STRUCTURES
                && s.terrainAdaptation() == TerrainAdjustment.BEARD_THIN;
    }

    /**
     * Whether water reaches a piece -- a channel, its banks or a lake within a couple of blocks of it, or the sea under it
     * -- or a sinkhole opens under it.
     */
    private static boolean wet(BoundingBox box) {
        int x0 = box.minX() - MARGIN, x1 = box.maxX() + MARGIN, z0 = box.minZ() - MARGIN, z1 = box.maxZ() + MARGIN;
        for (int x = x0; ; x = Math.min(x + STEP, x1)) {
            for (int z = z0; ; z = Math.min(z + STEP, z1)) {
                RiverNetwork.At a = RiverNetwork.at(x, z);
                // The water stands out to where the cut wall climbs through it, a block and a half past the bed.
                if (a.within(1.5)) return true;
                // Nor on the sea: a piece laid over ground the sea covers is built on a foundation the generator
                // raises out of the water, and at a river's mouth that foundation shut the river off from the sea.
                if (RawGround.heightAt(x, z) < SEA_DRY) return true;
                // Nor in a sinkhole, which is cut after the village is laid out.
                if (com.jeladastudios.ftsgeology.worldgen.Dolines.covering(x, z) != null) return true;
                if (z == z1) break;
            }
            if (x == x1) break;
        }
        return false;
    }

    /** How far under a river's bed, or over its water, a piece may reach and still be in it, in blocks. */
    private static final int REACH_DOWN = 2;

    /** Structures that belong in the water, and are left there: the sea's ruins, wrecks and the like. */
    private static final TagKey<Structure> KEEPS_TO_WATER = TagKey.create(Registries.STRUCTURE,
            new ResourceLocation("fts_geology", "keeps_to_water"));

    /** Whether a structure is kept out of the rivers: any built on the surface, but those that belong in the water. */
    private static boolean keptFromWater(Holder<Structure> holder) {
        return WorldgenRevision.has(WorldgenRevision.RIVER_STRUCTURES)
                && holder.value().step() == GenerationStep.Decoration.SURFACE_STRUCTURES && !holder.is(KEEPS_TO_WATER);
    }

    /**
     * Whether a structure's first piece -- the portal, the temple, the hut itself -- stands in a channel's or a lake's
     * water, or over a sinkhole. Its other pieces, a jetty, may reach in. Only a piece that reaches up into the water
     * counts: another mod's cave cabins and towers are built at the surface's step but deep under the ground, and a
     * river over one is nothing to it.
     */
    static boolean inWater(StructureStart start) {
        List<StructurePiece> pieces = start.getPieces();
        if (pieces.isEmpty()) return false;
        BoundingBox box = pieces.get(0).getBoundingBox();
        for (int x = box.minX(); ; x = Math.min(x + STEP, box.maxX())) {
            for (int z = box.minZ(); ; z = Math.min(z + STEP, box.maxZ())) {
                RiverNetwork.At a = RiverNetwork.at(x, z);
                // From the deeper of the two floors: a shaped bed (BED_PROFILES) goes under the mean bed at a bend.
                if (a.within(1.5) && box.maxY() >= Math.min(a.bed(), a.floor()) - REACH_DOWN
                        && box.minY() <= a.water() + REACH_DOWN) return true;
                if (box.maxY() >= RawGround.heightAt(x, z) - REACH_DOWN
                        && com.jeladastudios.ftsgeology.worldgen.Dolines.covering(x, z) != null) return true;
                if (z == box.maxZ()) break;
            }
            if (x == box.maxX()) break;
        }
        return false;
    }

    /** Structures that belong under the ground and are not built where the sea's floor would lay them bare. */
    private static final TagKey<Structure> KEPT_UNDER_GROUND = TagKey.create(Registries.STRUCTURE,
            new ResourceLocation("fts_geology", "kept_under_ground"));

    /**
     * How far under the sea's floor a piece's top may stay and still be in the water, in blocks: a corridor roofed by two
     * blocks of floor is all but open.
     */
    private static final int SEA_REACH = 2;
    /** Blocks between the columns a whole start is first looked over at, to pass by one nowhere near the sea. */
    private static final int SEA_COARSE = 16;
    /**
     * How far over the sea's surface the ground may stand at those columns and still have the sea between them: a
     * cliff's foot or a narrow inlet between two samples sixteen blocks apart lies at most this much lower.
     */
    private static final double SEA_NEAR = 16.0;

    /** The ground's height at a column, in blocks, for {@link #reachesSeaFloor}. */
    @FunctionalInterface
    interface Ground {
        double at(int x, int z);
    }

    /**
     * Every start of a structure that belongs under the ground ({@link #KEPT_UNDER_GROUND}) is taken away whole where
     * one of its pieces reaches up to the sea's floor. The trial chambers start at a fixed depth, twenty to forty under
     * nought, and the relief world's open sea is deeper than that nearly everywhere: their halls stood bare on the floor
     * with the sea over them. Taken away whole, not piece by piece: a chamber missing its rooms leaves corridors open into
     * the rock and spawners in broken halls. Read off the ground's own function ({@link RawGround#coarseAt}, the broad
     * ground in the relief world) and never a block, so it answers the same on any thread and in any order.
     */
    private static void keepUnderGround(Registry<Structure> all, ChunkAccess chunk) {
        for (Map.Entry<Structure, StructureStart> e : new ArrayList<>(chunk.getAllStarts().entrySet())) {
            StructureStart start = e.getValue();
            if (!start.isValid()) continue;
            Holder<Structure> holder = all.wrapAsHolder(e.getKey());
            if (!holder.is(KEPT_UNDER_GROUND)) continue;
            UNDER.increment();
            List<BoundingBox> boxes = new ArrayList<>();
            for (StructurePiece piece : start.getPieces()) boxes.add(piece.getBoundingBox());
            if (reachesSeaFloor(boxes, start.getBoundingBox(), RawGround::coarseAt)) {
                chunk.setStartForStructure(e.getKey(), StructureStart.INVALID_START);
                UNDER_GONE.increment();
                tellUnder(holder, start);
            }
        }
    }

    /**
     * Every ruin of the sea ({@code #minecraft:ocean_ruin}) with a piece that would stand out of the water is taken away
     * whole. The game asks only whether the biome is an ocean and lays each piece on the floor under it; the relief
     * world's oceans run up a gentle shelf to the beach, and a tower stood in the shallows with its feet wet.
     */
    private static void keepRuinsCovered(Registry<Structure> all, ChunkAccess chunk) {
        for (Map.Entry<Structure, StructureStart> e : new ArrayList<>(chunk.getAllStarts().entrySet())) {
            if (!e.getValue().isValid() || !all.wrapAsHolder(e.getKey()).is(net.minecraft.tags.StructureTags.OCEAN_RUIN)) continue;
            for (StructurePiece piece : e.getValue().getPieces()) {
                BoundingBox b = piece.getBoundingBox();
                if (!standsOut(b.maxY() - b.minY() + 1, RawGround.coarseAt((b.minX() + b.maxX()) / 2, (b.minZ() + b.maxZ()) / 2))) continue;
                chunk.setStartForStructure(e.getKey(), StructureStart.INVALID_START);
                break;
            }
        }
    }

    /**
     * Whether a ruin's piece laid on the sea's floor at {@code floor} comes out of the water. The game's templates stand
     * in boxes higher than themselves: the small ones, seven high, are filled nearly to the top, the large ones, sixteen
     * high, hold from five blocks to thirteen and are taken for twelve.
     */
    static boolean standsOut(int box, double floor) {
        return Math.floor(floor) + (box > 12 ? box * 0.75 : box - 1) >= SEA_DRY;
    }

    /**
     * Whether any of the boxes reaches up to within {@link #SEA_REACH} of the ground at a column the sea covers, the
     * columns taken every {@link #STEP} blocks across each box, its edges too. The whole box is first looked over every
     * {@link #SEA_COARSE} blocks: where no column there comes near the sea's surface, none of the pieces is looked at.
     * A ground that cannot be read (NaN) is never the sea's.
     */
    static boolean reachesSeaFloor(List<BoundingBox> boxes, BoundingBox whole, Ground ground) {
        if (boxes.isEmpty()) return false;
        boolean near = false;
        for (int x = whole.minX(); !near; x = Math.min(x + SEA_COARSE, whole.maxX())) {
            for (int z = whole.minZ(); ; z = Math.min(z + SEA_COARSE, whole.maxZ())) {
                if (ground.at(x, z) < SEA_DRY + SEA_NEAR) {
                    near = true;
                    break;
                }
                if (z == whole.maxZ()) break;
            }
            if (x == whole.maxX()) break;
        }
        if (!near) return false;
        // Pieces overlap and share columns: each column is read once.
        it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap seen = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();
        for (BoundingBox box : boxes) {
            for (int x = box.minX(); ; x = nextColumn(x, box.maxX())) {
                for (int z = box.minZ(); ; z = nextColumn(z, box.maxZ())) {
                    long key = ((long) x << 32) | (z & 0xFFFFFFFFL);
                    double g;
                    if (seen.containsKey(key)) {
                        g = seen.get(key);
                    } else {
                        g = ground.at(x, z);
                        seen.put(key, g);
                    }
                    if (g < SEA_DRY && box.maxY() >= g - SEA_REACH) return true;
                    if (z == box.maxZ()) break;
                }
                if (x == box.maxX()) break;
            }
        }
        return false;
    }

    /**
     * The next column across a box: the next multiple of {@link #STEP}, so that boxes side by side read the same columns,
     * and the box's far edge last.
     */
    static int nextColumn(int at, int max) {
        return Math.min(Math.floorDiv(at, STEP) * STEP + STEP, max);
    }

    private static final LongAdder UNDER = new LongAdder(), UNDER_GONE = new LongAdder();
    private static final AtomicInteger TOLD_UNDER = new AtomicInteger();

    private static void tellUnder(Holder<Structure> holder, StructureStart start) {
        if (TOLD_UNDER.incrementAndGet() > 100) return;
        BoundingBox b = start.getBoundingBox();
        com.jeladastudios.ftsgeology.util.Diagnostics.info("{} at {} {}: reaches the sea floor, not built; so far {} of {}",
                holder.unwrapKey().map(k -> k.location().toString()).orElse("?"), (b.minX() + b.maxX()) / 2, (b.minZ() + b.maxZ()) / 2,
                UNDER_GONE.sum(), UNDER.sum());
    }

    /**
     * For tools (round 183): the structures that start in a square of chunks round a place, the chunks made up to
     * their starts where they are not yet, by kind: how many, and how many of them stand in the water.
     */
    public static String scanStructures(ServerLevel level, int cx, int cz, int half) {
        Registry<Structure> all = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Map<String, int[]> kinds = new TreeMap<>();
        int total = 0, wet = 0;
        for (int i = cx - half; i <= cx + half; i++) {
            for (int k = cz - half; k <= cz + half; k++) {
                ChunkAccess c = level.getChunk(i, k, ChunkStatus.STRUCTURE_STARTS, true);
                if (c == null) continue;
                for (Map.Entry<Structure, StructureStart> e : c.getAllStarts().entrySet()) {
                    StructureStart s = e.getValue();
                    if (!s.isValid()) continue;
                    ResourceLocation id = all.getKey(e.getKey());
                    int[] n = kinds.computeIfAbsent(id == null ? "?" : id.toString(), q -> new int[2]);
                    n[0]++;
                    total++;
                    if (inWater(s)) {
                        n[1]++;
                        wet++;
                    }
                }
            }
        }
        StringBuilder b = new StringBuilder(String.format(Locale.ROOT,
                "structures starting within %d chunks of %d,%d: %d, %d with their first piece in the water;", half, cx, cz, total, wet));
        for (Map.Entry<String, int[]> e : kinds.entrySet()) {
            b.append(' ').append(e.getKey()).append(' ').append(e.getValue()[0]);
            if (e.getValue()[1] > 0) b.append(" (").append(e.getValue()[1]).append(" wet)");
        }
        return b.append("; ").append(summary()).toString();
    }

    /** How the villages have fared so far, for the river log line. */
    public static String summary() {
        return String.format(Locale.ROOT, "%d villages laid out, %d of their %d pieces in the water taken away, "
                + "%d not built; %d other surface structures, %d of them in the water not built; %d columns kept from the carvers; "
                + "%d structures kept under the ground, %d of them reaching the sea floor not built",
                VILLAGES.sum(), DROPPED.sum(), PIECES.sum(), GONE.sum(), OTHERS.sum(), OTHERS_GONE.sum(), GUARDED.sum(),
                UNDER.sum(), UNDER_GONE.sum());
    }

    private static final LongAdder OTHERS = new LongAdder(), OTHERS_GONE = new LongAdder();
    private static final AtomicInteger TOLD_OTHERS = new AtomicInteger();

    private static void tellOther(Holder<Structure> holder, StructureStart start) {
        if (TOLD_OTHERS.incrementAndGet() > 100) return;
        BoundingBox b = start.getBoundingBox();
        com.jeladastudios.ftsgeology.util.Diagnostics.info("{} at {} {}: in the water, not built",
                holder.unwrapKey().map(k -> k.location().toString()).orElse("?"), (b.minX() + b.maxX()) / 2, (b.minZ() + b.maxZ()) / 2);
    }

    /** The first hundred villages the water changed, each with where it is, so one can be gone and looked at. */
    private static final AtomicInteger TOLD = new AtomicInteger();

    private static void tell(StructureStart start, int taken, int of, boolean gone) {
        if (TOLD.incrementAndGet() > 100) return;
        BoundingBox b = start.getBoundingBox();
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Village at {} {}: {}; so far {}", (b.minX() + b.maxX()) / 2, (b.minZ() + b.maxZ()) / 2,
                gone ? "its middle is in the water, not built" : taken + " of its " + of + " pieces in the water taken away",
                summary());
    }
}
