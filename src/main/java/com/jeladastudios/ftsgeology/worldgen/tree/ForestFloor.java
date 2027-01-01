// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone;
import com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs;
import com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import com.jeladastudios.ftsgeology.worldgen.tree.FloorPlan.Thing;
import com.jeladastudios.ftsgeology.worldgen.tree.FloorPlan.Timber;
import com.jeladastudios.ftsgeology.worldgen.tree.FloorPlan.Wood;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * The floor of the relief world's woods (FOREST_FLOOR): what {@link FloorPlan} lays out, written into the world, and the
 * litter, the moss and the ferns round it. The woods stood on bare grass.
 *
 * <h2>In two goes</h2>
 * The logs, the stumps and the stones go down before the trees ({@link #generate}), so that no trunk stands in a log: the
 * trees and the grass take the ground that is left, and snow falls on it all. The rest comes at the very end, with the half
 * steps ({@link SurfaceSlabs#lay}): the litter, the moss and the ferns under them ({@link #dress}), and once they are in
 * the carpets of moss, the mushrooms and the dry twigs ({@link Dressing#strew}), which can lie on whole blocks alone.
 *
 * <h2>Over a chunk's edge</h2>
 * Whether a thing lies somewhere, and every block of it, comes from the seed and the terrain's functions, kept by the
 * square it belongs to; each chunk writes its own columns of the squares round it. Of other chunks only the marked
 * structures are read, and they were final long before. The litter goes by noises over the land.
 *
 * <h2>What it is to the rest of the mod</h2>
 * Logs, moss, podzol and mossy cobblestone all count as the land's own, never as a build. A log on its side is no trunk
 * ({@link #lying}, {@link #crownless}): it holds no crown and binds no slope. The stones are taken off the ground where a
 * spring or a geyser is built ({@link #unstone}). The far view draws the litter and moss ({@link #mapFloor}), not what lies on them.
 */
public final class ForestFloor {

    private ForestFloor() {}

    /** Whether a level's new land gets it: the relief world's overworld, made since the revision, with a share over nothing. */
    public static boolean on(ServerLevel level) {
        return WorldgenRevision.has(WorldgenRevision.FOREST_FLOOR) && Relief.active() && level.dimension() == Level.OVERWORLD
                && GeologyWorld.isOwn(level) && !TfcCompat.active() && GeyserConfig.FOREST_FLOOR.get() > 0;
    }

    private static final LongAdder CHUNKS = new LongAdder(), THINGS = new LongAdder(), BLOCKS = new LongAdder(), LITTER = new LongAdder(),
            PLANTS = new LongAdder(), CELL_NANOS = new LongAdder(), LAY_NANOS = new LongAdder(), DRESS_NANOS = new LongAdder();

    // ---------------------------------------------------------------- which wood

    /** The wood a biome is, before its climate is asked; null for none. */
    static Wood wood(Holder<Biome> b) {
        var key = b.unwrapKey().orElse(null);
        if (key == null) return null;
        String path = key.location().getPath();
        if (key.location().getNamespace().equals(GeysersMod.MODID)) {
            return switch (path) {
                case "subalpine_forest" -> Wood.DAMP;
                case "montane_forest" -> Wood.MIXED;
                case "autumn_forest" -> Wood.AUTUMN;
                case "larch_forest" -> Wood.DRY;
                case "treeline" -> Wood.OPEN;
                default -> null;
            };
        }
        if (b.is(BiomeTags.IS_BEACH) || b.is(BiomeTags.IS_RIVER) || b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_JUNGLE)
                || b.is(BiomeTags.IS_SAVANNA) || b.is(Biomes.GROVE) || b.is(Biomes.CHERRY_GROVE)) return null;
        if (key == Biomes.SNOWY_TAIGA) return Wood.OPEN;
        if (key == Biomes.DARK_FOREST) return Wood.CLOSE;
        if (b.is(BiomeTags.IS_TAIGA)) return Wood.DAMP;
        if (key == Biomes.WINDSWEPT_FOREST) return Wood.MIXED;
        return b.is(BiomeTags.IS_FOREST) ? Wood.MIXED : null;
    }

    /** The driest a damp wood may be, and the wettest a dry one is called, of the climate's -1 to 1. */
    private static final double DAMP_FROM = -0.05, DRY_TO = -0.4;

    /** The wood a biome is under a climate of this humidity: no damp wood in dry country, and a wet one is richer. */
    static Wood wood(Wood own, double humidity) {
        if (own == Wood.DAMP) return humidity < DRY_TO ? Wood.DRY : humidity < DAMP_FROM ? Wood.MIXED : Wood.DAMP;
        if (own == Wood.MIXED) return humidity < DRY_TO ? Wood.DRY : humidity > 0.35 ? Wood.CLOSE : Wood.MIXED;
        return own;
    }

    /** How damp a wood's floor is, 0 to 1, by the climate and the kind of wood. */
    static double damp(Wood w, double humidity) {
        double d = Math.max(0, Math.min(1, (humidity + 0.4) / 0.8));
        return switch (w) {
            case DAMP -> 0.55 + 0.45 * d;
            case CLOSE -> 0.45 + 0.55 * d;
            case MIXED -> 0.2 + 0.6 * d;
            case AUTUMN -> 0.15 + 0.35 * d;
            case DRY, OPEN -> 0.12 * d;
        };
    }

    /** The land as the plan asks of it, for one square: the last place's biome and climate are kept, as are the feet of the big trees. */
    private static final class World implements FloorPlan.Land {
        private final ServerLevel level;
        private final BiomeSource source;
        private final Climate.Sampler sampler;
        private final int sea;
        private int lastX, lastZ;
        private Holder<Biome> biome;
        private double humidity;
        private int treesX, treesZ;
        private List<BigTrees.Spot> trees;

        World(ServerLevel level) {
            this.level = level;
            sampler = level.getChunkSource().randomState().sampler();
            source = level.getChunkSource().getGenerator().getBiomeSource();
            sea = level.getSeaLevel();
        }

        private void at(int x, int z) {
            if (biome != null && lastX == x && lastZ == z) return;
            lastX = x;
            lastZ = z;
            // From the source, not a chunk's: every chunk round it must get the one answer.
            biome = source.getNoiseBiome(x >> 2, top(x, z) + 1 >> 2, z >> 2, sampler);
            humidity = ColumnClimate.warmth(sampler, x & ~15, z & ~15).humidity();
        }

        @Override
        public int top(int x, int z) {
            return ReliefChunkGenerator.top(x, z);
        }

        @Override
        public Wood wood(int x, int z) {
            at(x, z);
            Wood own = ForestFloor.wood(biome);
            return own == null ? null : ForestFloor.wood(own, humidity);
        }

        @Override
        public double damp(int x, int z) {
            return ForestFloor.damp(wood(x, z), humidity);
        }

        @Override
        public Timber timber(int x, int z, double roll) {
            at(x, z);
            String path = biome.unwrapKey().map(k -> k.location().getPath()).orElse("");
            return switch (path) {
                // As its trees are drawn (the biome's own features).
                case "montane_forest" -> roll < 0.4 ? Timber.SPRUCE : roll < 0.75 ? Timber.OAK : Timber.BIRCH;
                case "autumn_forest" -> BigTrees.aspen(ColumnClimate.warmth(sampler, x, z).humidity(), x, z) ? Timber.BIRCH : Timber.OAK;
                case "birch_forest", "old_growth_birch_forest" -> Timber.BIRCH;
                case "dark_forest" -> roll < 0.8 ? Timber.DARK_OAK : Timber.OAK;
                case "forest", "flower_forest" -> roll < 0.75 ? Timber.OAK : Timber.BIRCH;
                default -> biome.is(BiomeTags.IS_TAIGA) || path.equals("treeline") || roll < 0.6 ? Timber.SPRUCE : Timber.OAK;
            };
        }

        @Override
        public boolean giants(int x, int z) {
            at(x, z);
            return biome.is(Biomes.OLD_GROWTH_SPRUCE_TAIGA) || biome.is(Biomes.OLD_GROWTH_PINE_TAIGA) || biome.is(Biomes.DARK_FOREST);
        }

        @Override
        public boolean free(int x, int z) {
            int t = top(x, z);
            return t > sea + 1 && !BigTrees.taken(level, x, z, t);
        }

        @Override
        public boolean open(int x, int z) {
            int t = top(x, z);
            if (t <= sea + 1 || SurfaceSlabs.wetOver(x, z, t, sea) || BigTrees.inBed(x, z)) return false;
            if (trees == null || treesX != x >> 4 || treesZ != z >> 4) {
                treesX = x >> 4;
                treesZ = z >> 4;
                trees = BigTrees.ofChunk(level, treesX, treesZ);
            }
            for (BigTrees.Spot s : trees) {
                TreeShape shape = s.stand().shape();
                // Clear of the trunk by a block, and of a giant's roots.
                int d = Math.max(Math.abs(x - s.stand().x()), Math.abs(z - s.stand().z()));
                if (d > 6) continue;
                if (shape.footX.length > 4 && d < 5) return false;
                for (int i = 0; i < shape.footX.length; i++) {
                    if (Math.abs(s.stand().x() + TreeShape.turnX(shape.footX[i], shape.footZ[i], s.stand().turn()) - x) <= 1
                            && Math.abs(s.stand().z() + TreeShape.turnZ(shape.footX[i], shape.footZ[i], s.stand().turn()) - z) <= 1) return false;
                }
            }
            return true;
        }
    }

    // ---------------------------------------------------------------- the squares

    /** What each square holds, kept: nine chunks ask. Of one world, by its seed, climate and share. */
    private static final ConcurrentHashMap<Long, Thing[]> KNOWN = new ConcurrentHashMap<>();
    private static volatile Object knownOf;
    private static volatile long knownSeed;
    private static volatile double knownShare;
    private static final int KEPT = 20_000;

    /** The things that reach into a chunk and that no structure stands in the way of. */
    private static List<Thing> things(WorldGenLevel level, ChunkPos cp) {
        ServerLevel server = level.getLevel();
        Object sampler = server.getChunkSource().randomState().sampler();
        long seed = Relief.seed();
        double share = GeyserConfig.FOREST_FLOOR.get();
        if (knownOf != sampler || knownSeed != seed || knownShare != share || KNOWN.size() > KEPT) {
            synchronized (KNOWN) {
                KNOWN.clear();
                knownOf = sampler;
                knownSeed = seed;
                knownShare = share;
            }
        }
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ();
        List<Thing> out = new ArrayList<>(4);
        for (int cx = cp.x - 1; cx <= cp.x + 1; cx++) {
            for (int cz = cp.z - 1; cz <= cp.z + 1; cz++) {
                long key = ChunkPos.asLong(cx, cz);
                Thing[] cell = KNOWN.get(key);
                if (cell == null) {
                    long t0 = System.nanoTime();
                    cell = FloorPlan.cell(seed, cx, cz, share, new World(server));
                    // On the server's thread the ground away from a built tile is told without its rivers: not to be kept.
                    if (!server.getServer().isSameThread()) KNOWN.put(key, cell);
                    CELL_NANOS.add(System.nanoTime() - t0);
                }
                // A block to spare: the litter round a thing goes over the edge with it.
                for (Thing t : cell) if (t.touches(x0 - 2, z0 - 2, x0 + 17, z0 + 17) && !builtOver(level, t)) out.add(t);
            }
        }
        return out;
    }

    /** Whether a structure on the surface reaches into a chunk the thing has a block in, or lies close by it. */
    private static boolean builtOver(WorldGenLevel level, Thing t) {
        for (int cx = t.minX - 4 >> 4; cx <= t.maxX + 4 >> 4; cx++) {
            for (int cz = t.minZ - 4 >> 4; cz <= t.maxZ + 4 >> 4; cz++) {
                if (structure(level, cx, cz)) return true;
            }
        }
        return false;
    }

    public static boolean structure(WorldGenLevel level, int cx, int cz) {
        ChunkAccess c = level.getChunk(cx, cz, ChunkStatus.STRUCTURE_REFERENCES, false);
        return c != null && SurfaceSlabs.structureIn(c);
    }

    // ---------------------------------------------------------------- the first go: logs, stumps, stones

    private static BlockState log(Timber t) {
        return switch (t) {
            case SPRUCE -> Blocks.SPRUCE_LOG.defaultBlockState();
            case OAK -> Blocks.OAK_LOG.defaultBlockState();
            case BIRCH -> Blocks.BIRCH_LOG.defaultBlockState();
            case DARK_OAK -> Blocks.DARK_OAK_LOG.defaultBlockState();
        };
    }

    private static BlockState state(Thing t, int i) {
        return switch (t.part[i]) {
            case FloorPlan.LOG_X -> log(t.timber).setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
            case FloorPlan.LOG_Z -> log(t.timber).setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
            case FloorPlan.LOG_Y -> log(t.timber);
            case FloorPlan.MOSSY -> Blocks.MOSSY_COBBLESTONE.defaultBlockState();
            case FloorPlan.COBBLE -> Blocks.COBBLESTONE.defaultBlockState();
            case FloorPlan.STONE -> Blocks.STONE.defaultBlockState();
            default -> Blocks.ANDESITE.defaultBlockState();
        };
    }

    /** Lays this chunk's columns of the logs, the stumps and the stones that reach it; how many blocks. */
    public static int generate(WorldGenLevel level, ChunkPos cp) {
        if (!on(level.getLevel())) return 0;
        CHUNKS.increment();
        long t0 = System.nanoTime();
        int laid = 0, x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ();
        ChunkAccess chunk = null;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (Thing t : things(level, cp)) {
            if (t.x[0] >> 4 == cp.x && t.z[0] >> 4 == cp.z) THINGS.increment();
            if (chunk == null) chunk = level.getChunk(cp.x, cp.z);
            boolean[] refused = new boolean[t.x.length];
            for (int i = 0; i < t.x.length; i++) {
                int x = t.x[i], z = t.z[i];
                if (x < x0 || x > x0 + 15 || z < z0 || z > z0 + 15) continue;
                // Not over a hole: a cave's mouth, a sinkhole's edge, water that came since.
                BlockState ground = chunk.getBlockState(at.set(x, t.ground[i], z));
                refused[i] = ground.isAir() || !ground.getFluidState().isEmpty() || ground.is(BlockTags.ICE);
                if (refused[i]) continue;
                BlockState was = chunk.getBlockState(at.set(x, t.y[i], z));
                refused[i] = !was.isAir() && !(was.canBeReplaced() && was.getFluidState().isEmpty());
            }
            t.drop(refused);
            for (int i = 0; i < t.x.length; i++) {
                int x = t.x[i], z = t.z[i];
                if (refused[i] || x < x0 || x > x0 + 15 || z < z0 || z > z0 + 15) continue;
                chunk.setBlockState(at.set(x, t.y[i], z), state(t, i), false);
                laid++;
            }
        }
        BLOCKS.add(laid);
        LAY_NANOS.add(System.nanoTime() - t0);
        return laid;
    }

    // ---------------------------------------------------------------- the second go: litter, moss, ferns

    /** A chunk's floor half made: where the half steps may not go, and what is to be strewn once they are in. */
    public static final class Dressing {
        private final int x0, z0;
        private final int[] ground = new int[256];
        private final boolean[] under = new boolean[256];
        /** To be laid on the ground: a {@link FloorPlan} top, or {@link #TWIGS}. */
        private final byte[] want = new byte[256];
        private List<Thing> things = List.of();

        private Dressing(int x0, int z0) {
            this.x0 = x0;
            this.z0 = z0;
        }

        /** Whether a fallen thing lies on a column of the chunk or over it. */
        public boolean under(int dx, int dz) {
            return under[dx * 16 + dz];
        }

        /** Carpets of moss, mushrooms and dry twigs, on whole blocks with nothing on them. */
        public void strew(ChunkAccess chunk) {
            long t0 = System.nanoTime();
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            int n = 0;
            for (Thing t : things) {
                for (int i = 0; i < t.x.length; i++) {
                    int x = t.x[i], y = t.y[i], z = t.z[i];
                    if (t.over[i] == FloorPlan.BARE || x < x0 || x > x0 + 15 || z < z0 || z > z0 + 15) continue;
                    if (!chunk.getBlockState(at.set(x, y, z)).is(state(t, i).getBlock())) continue;
                    if (!chunk.getBlockState(at.set(x, y + 1, z)).isAir()) continue;
                    chunk.setBlockState(at, top(t.over[i]), false);
                    n++;
                }
            }
            for (int c = 0; c < 256; c++) {
                if (want[c] == FloorPlan.BARE) continue;
                int x = x0 + (c >> 4), z = z0 + (c & 15), y = ground[c];
                if (!chunk.getBlockState(at.set(x, y, z)).is(BlockTags.DIRT)) continue;
                BlockState over = chunk.getBlockState(at.set(x, y + 1, z));
                if (!over.isAir() && !over.is(Blocks.GRASS)) continue;
                chunk.setBlockState(at, top(want[c]), false);
                n++;
            }
            PLANTS.add(n);
            DRESS_NANOS.add(System.nanoTime() - t0);
        }
    }

    private static final byte TWIGS = 4;

    private static BlockState top(byte over) {
        return switch (over) {
            case FloorPlan.MOSS -> Blocks.MOSS_CARPET.defaultBlockState();
            case FloorPlan.BROWN -> Blocks.BROWN_MUSHROOM.defaultBlockState();
            case FloorPlan.RED -> Blocks.RED_MUSHROOM.defaultBlockState();
            default -> Blocks.DEAD_BUSH.defaultBlockState();
        };
    }

    private static final long LITTER_AT = 0x4C495454L, MOSS_AT = 0x4D4F5353L, FERN_AT = 0x4645524EL, ROLLS = 0x524F4C4CL;

    /** A patchy field over the ground, 0 to 1, frayed at its edges: broad patches with bays and single spots by them. */
    static double patch(long seed, int x, int z, long salt, int size) {
        return 0.52 * LeafHues.noise(x, z, size, seed ^ salt) + 0.3 * LeafHues.noise(x, z, Math.max(3, size * 2 / 5), seed ^ salt + 1)
                + 0.18 * LeafHues.noise(x, z, 3, seed ^ salt + 2);
    }

    /**
     * How high {@link #patch} must stand for a share of the ground to lie over it: its values lie round a half, about a
     * sixth either way.
     */
    public static double line(double share) {
        if (share <= 0) return 2;
        if (share >= 1) return -1;
        double at = share * (LINES.length - 1);
        int i = (int) at;
        return LINES[i] + (LINES[i + 1] - LINES[i]) * (at - i);
    }

    /** {@link #line} by even steps of the share. */
    private static final double[] LINES = new double[513];

    static {
        for (int i = 0; i < LINES.length; i++) {
            double share = Math.max(0.0005, Math.min(0.9995, i / (LINES.length - 1.0)));
            // The normal's own quantile, near enough (Tukey's lambda).
            LINES[i] = 0.5 + 0.145 * (StrictMath.pow(1 - share, 0.135) - StrictMath.pow(share, 0.135)) / 0.1975;
        }
    }

    /**
     * What the terrain map paints a sample of a wood's turf with, for the far view: {@link #dress}'s litter and moss by the
     * same fields, lines and dice, from the seed, the biome and the climate alone; null where the grass stays. No block is
     * read, so what the chunks know of their blocks is left out: the thicker litter by a fallen log, the clear ground by a
     * village, and the grass some half steps keep. {@code slope} is the ground's, blocks to a block.
     */
    public static Block mapFloor(ServerLevel level, Holder<Biome> biome, int x, int z, double slope) {
        if (!on(level)) return null;
        Wood w = wood(biome);
        if (w == null) return null;
        double much = GeyserConfig.FOREST_FLOOR.get();
        if (much <= 0 || ReliefYellowstone.thermal(x, z) > 0 || ReliefYellowstone.reserved(x, z, 14) || ReliefYellowstone.valleyMeadow(x, z)) return null;
        double humidity = ColumnClimate.blend(ColumnClimate.corners(level, x & ~15, z & ~15), x & 15, z & 15).humidity();
        w = wood(w, humidity);
        double damp = damp(w, humidity);
        long seed = Relief.seed(), h = SeedHash.hash(seed, x, z, ROLLS);
        double fray = 0.09 * (SeedHash.rand01(SeedHash.mix(h + 4)) - 0.5);
        if (w.moss > 0) {
            double mossy = patch(seed, x, z, MOSS_AT, 11) + fray, wet = w.moss * (0.4 + 0.9 * damp) * much;
            if (mossy > line(Math.min(0.9, w == Wood.DAMP ? 0.4 * wet : wet))) return Blocks.MOSS_BLOCK;
            if (mossy > line(Math.min(0.9, wet))) return SeedHash.rand01(SeedHash.mix(h + 2)) < 0.1 ? Blocks.ROOTED_DIRT : Blocks.PODZOL;
        }
        if (patch(seed, x, z, LITTER_AT, 17) + fray <= line(Math.min(0.9, w.litter * much))) return null;
        double bare = w == Wood.DRY || w == Wood.OPEN ? 0.34 : 0.1 + 0.14 * (1 - damp);
        if (slope > 0.09) bare = Math.max(bare, w == Wood.DAMP ? 0.16 : 0.26);
        double spot = 0.6 * LeafHues.noise(x, z, 5, seed ^ LITTER_AT + 7) + 0.4 * SeedHash.rand01(SeedHash.mix(h + 1));
        return spot >= bare * 0.8 + 0.06 ? Blocks.PODZOL : SeedHash.rand01(SeedHash.mix(h + 2)) < 0.75 ? Blocks.COARSE_DIRT : Blocks.ROOTED_DIRT;
    }

    /** Whether half steps in the litter may stay grass: in worlds made before CLIMATE_RIFTS. */
    public static boolean grassSteps() {
        return !com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CLIMATE_RIFTS);
    }

    /** Whether a half step in the litter stays grass, by {@link #dress}'s own field and die. */
    static boolean grassStep(long seed, int x, int z) {
        return 0.6 * LeafHues.noise(x, z, 5, seed ^ LITTER_AT + 7)
                + 0.4 * SeedHash.rand01(SeedHash.mix(SeedHash.hash(seed, x, z, ROLLS) + 3)) > 0.48;
    }

    /**
     * {@link #grassStep} for the far view, which asks it of column after column: the field's lattice is kept as it is worked
     * out. For one thread at a time.
     */
    public static final class StepGrass {
        private static final double[] EASE = new double[5];

        static {
            for (int i = 0; i < 5; i++) EASE[i] = i / 5.0 * (i / 5.0) * (3 - 2 * (i / 5.0));
        }

        private final long seed, salt;
        private final int[] is = new int[256], js = new int[256];
        private final double[] corner = new double[256];

        public StepGrass(long seed) {
            this.seed = seed;
            salt = seed ^ LITTER_AT + 7;
            java.util.Arrays.fill(is, Integer.MIN_VALUE);
        }

        private double corner(int i, int j) {
            int k = (i & 15) << 4 | j & 15;
            if (is[k] != i || js[k] != j) {
                is[k] = i;
                js[k] = j;
                corner[k] = SeedHash.rand01(SeedHash.hash(salt, i, j, 1));
            }
            return corner[k];
        }

        public boolean at(int x, int z) {
            int i = Math.floorDiv(x, 5), j = Math.floorDiv(z, 5);
            double u = EASE[x - 5 * i], v = EASE[z - 5 * j], a = corner(i, j), b = corner(i + 1, j), c = corner(i, j + 1), d = corner(i + 1, j + 1);
            return 0.6 * ((a + (b - a) * u) * (1 - v) + (c + (d - c) * u) * v)
                    + 0.4 * SeedHash.rand01(SeedHash.mix(SeedHash.hash(seed, x, z, ROLLS) + 3)) > 0.48;
        }
    }

    /** How steep the ground is at a column of the heights {@link #dress} is given, blocks to a block. */
    private static double slope(double[] h, int k) {
        return Math.max(Math.abs(h[k + 1] - h[k - 1]), Math.abs(h[k + 18] - h[k - 18])) / 2;
    }

    /** How far over its chunk's edge a {@link Patch} can be asked, blocks. */
    static final int RIM = 3;
    private static final int WIDE = 16 + 2 * RIM;

    /** {@link #patch} over one chunk and {@link #RIM} round it, its lattices drawn once and not at every column. */
    public static final class Patch {
        private final Lattice wide, mid, fine;

        public Patch(long seed, int x0, int z0, long salt, int size) {
            wide = new Lattice(x0, z0, size, seed ^ salt);
            mid = new Lattice(x0, z0, Math.max(3, size * 2 / 5), seed ^ salt + 1);
            fine = new Lattice(x0, z0, 3, seed ^ salt + 2);
        }

        public double at(int dx, int dz) {
            return 0.52 * wide.at(dx, dz) + 0.3 * mid.at(dx, dz) + 0.18 * fine.at(dx, dz);
        }
    }

    /** {@link LeafHues#noise} over one chunk and {@link #RIM} round it. */
    public static final class Lattice {
        private final int n;
        private final int[] i = new int[WIDE], j = new int[WIDE];
        private final double[] u = new double[WIDE], v = new double[WIDE], corner;

        public Lattice(int x0, int z0, int size, long salt) {
            int i0 = Math.floorDiv(x0 - RIM, size), j0 = Math.floorDiv(z0 - RIM, size);
            n = WIDE / size + 3;
            for (int d = 0; d < WIDE; d++) {
                double fx = (x0 - RIM + d) / (double) size, fz = (z0 - RIM + d) / (double) size;
                i[d] = (int) Math.floor(fx);
                j[d] = (int) Math.floor(fz);
                double a = fx - i[d], b = fz - j[d];
                i[d] -= i0;
                j[d] -= j0;
                u[d] = a * a * (3 - 2 * a);
                v[d] = b * b * (3 - 2 * b);
            }
            corner = new double[n * n];
            for (int a = 0; a < n; a++) {
                for (int b = 0; b < n; b++) corner[a * n + b] = SeedHash.rand01(SeedHash.hash(salt, i0 + a, j0 + b, 1));
            }
        }

        public double at(int dx, int dz) {
            dx += RIM;
            dz += RIM;
            int k = i[dx] * n + j[dz];
            double a = corner[k], b = corner[k + n], c = corner[k + 1], d = corner[k + n + 1];
            return (a + (b - a) * u[dx]) * (1 - v[dz]) + (c + (d - c) * u[dx]) * v[dz];
        }
    }

    /** The fewest blocks a patch of litter or moss is made of: fewer look laid by hand. */
    private static final int PATCH_LEAST = 4;

    /**
     * Whether the patch a column is in has {@link #PATCH_LEAST} blocks, corners touching. {@code in} has for the chunk
     * and {@link #RIM} round it 1 where the patch lies; {@code queue} and {@code seen} are for the search, {@code seen}
     * zeroed once a chunk.
     */
    static boolean wideEnough(byte[] in, int dx, int dz, int[] queue, int[] seen) {
        int from = (dx + RIM) * WIDE + dz + RIM, mark = from + 1, n = 0, end = 1;
        queue[0] = from;
        seen[from] = mark;
        for (int q = 0; q < end; q++) {
            int k = queue[q], a = k / WIDE, b = k % WIDE;
            if (++n >= PATCH_LEAST) return true;
            for (int o = 0; o < 9; o++) {
                int i = a + o / 3 - 1, j = b + o % 3 - 1, m = i * WIDE + j;
                if (i < 0 || i >= WIDE || j < 0 || j >= WIDE || in[m] == 0 || seen[m] == mark) continue;
                seen[m] = mark;
                queue[end++] = m;
            }
        }
        return false;
    }

    /** What {@link #dress} found out about a column of a wood, between telling the patches and laying them. */
    private static final class Column {
        Wood wood;
        double damp, much, r1, r2, r3;
        BlockState over;
        Block floor;
        /** At the edge of a patch of moss, where it thins out over the needles. */
        boolean rim, snowy;
    }

    /**
     * Turns the ground of a chunk's woods to litter and moss and sets its ferns, before the half steps. {@code h0} and {@code g} are the
     * ground over the chunk and one column round it, as {@link SurfaceSlabs#lay} has it. Null where there is nothing.
     */
    public static Dressing dress(WorldGenLevel level, ChunkAccess chunk, double[] h0, int[] g) {
        ServerLevel server = level.getLevel();
        if (!on(server)) return null;
        long t0 = System.nanoTime();
        ChunkPos cp = chunk.getPos();
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ(), sea = level.getSeaLevel();
        // The wood by its quarter squares, off the chunk itself: what a volcano has painted over is no wood any more.
        Wood[] own = new Wood[16];
        boolean any = false;
        for (int q = 0; q < 16; q++) {
            int x = x0 + (q >> 2) * 4 + 1, z = z0 + (q & 3) * 4 + 1, t = g[(x - x0 + 1) * 18 + z - z0 + 1];
            if (t == Integer.MIN_VALUE || t <= sea + 1) continue;
            own[q] = wood(chunk.getNoiseBiome(x >> 2, t + 1 >> 2, z >> 2));
            if (own[q] != null && (ReliefYellowstone.thermal(x, z) > 0 || ReliefYellowstone.reserved(x, z, 14) || ReliefYellowstone.valleyMeadow(x, z))) own[q] = null;
            any |= own[q] != null;
        }
        List<Thing> things = things(level, cp);
        if (!any && things.isEmpty()) {
            DRESS_NANOS.add(System.nanoTime() - t0);
            return null;
        }
        Dressing out = new Dressing(x0, z0);
        out.things = things;
        byte[] near = new byte[256];
        for (Thing t : things) {
            for (int i = 0; i < t.x.length; i++) {
                int dx = t.x[i] - x0, dz = t.z[i] - z0;
                for (int ox = -2; ox <= 2; ox++) {
                    for (int oz = -2; oz <= 2; oz++) {
                        int a = dx + ox, b = dz + oz;
                        if (a < 0 || a > 15 || b < 0 || b > 15) continue;
                        byte d = (byte) (3 - Math.max(Math.abs(ox), Math.abs(oz)));
                        if (d > near[a * 16 + b]) near[a * 16 + b] = d;
                        if (d == 3) out.under[a * 16 + b] = true;
                    }
                }
            }
        }
        // Thinner towards a village or any structure on the surface: a chunk with one has none, and its edge would show.
        boolean[] built = null;
        for (int k = 0; k < 9; k++) {
            if (k == 4 || !structure(level, cp.x + k / 3 - 1, cp.z + k % 3 - 1)) continue;
            if (built == null) built = new boolean[9];
            built[k] = true;
        }
        long seed = Relief.seed();
        double share = GeyserConfig.FOREST_FLOOR.get();
        ColumnClimate.At[] climate = ColumnClimate.corners(server, x0, z0);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        Patch litterAt = new Patch(seed, x0, z0, LITTER_AT, 17), mossAt = new Patch(seed, x0, z0, MOSS_AT, 11), fernsAt = new Patch(seed, x0, z0, FERN_AT, 13);
        Lattice bareAt = new Lattice(x0, z0, 5, seed ^ LITTER_AT + 7);
        int litter = 0, plants = 0;
        Column[] columns = new Column[256];
        double[] litterLine = new double[256], mossLine = new double[256];
        byte[] in = new byte[WIDE * WIDE];
        boolean grassSteps = grassSteps();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int c = dx * 16 + dz, x = x0 + dx, z = z0 + dz, t = g[(dx + 1) * 18 + dz + 1];
                out.ground[c] = t;
                if (t == Integer.MIN_VALUE || t <= sea + 1) continue;
                long h = SeedHash.hash(seed, x, z, ROLLS);
                // The biome's squares of four frayed: each column asks a place near its own.
                int jx = Math.max(0, Math.min(15, dx + (int) (h & 7) - 3)), jz = Math.max(0, Math.min(15, dz + (int) (h >> 3 & 7) - 3));
                Wood w = own[(jx >> 2) * 4 + (jz >> 2)];
                if (w == null) continue;
                BlockState ground = chunk.getBlockState(at.set(x, t, z));
                boolean turf = ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.DIRT);
                if (!turf && !ground.is(Blocks.PODZOL) && !ground.is(Blocks.COARSE_DIRT)) continue;
                BlockState over = chunk.getBlockState(at.set(x, t + 1, z));
                if (!over.getFluidState().isEmpty()) continue;
                double humidity = ColumnClimate.blend(climate, dx, dz).humidity();
                w = wood(w, humidity);
                double damp = damp(w, humidity), much = share * (built == null ? 1 : open(built, dx, dz));
                if (much <= 0) continue;
                double r1 = SeedHash.rand01(SeedHash.mix(h + 1)), r2 = SeedHash.rand01(SeedHash.mix(h + 2)), r3 = SeedHash.rand01(SeedHash.mix(h + 3));
                int by = near[c];
                // Scattered at its edge: a patch ends in single leaves, not in a line.
                double fray = 0.09 * (SeedHash.rand01(SeedHash.mix(h + 4)) - 0.5);
                double leaves = litterAt.at(dx, dz) + fray + (by == 2 ? 0.17 : by == 1 ? 0.07 : 0);
                double mossy = w.moss <= 0 ? 0 : mossAt.at(dx, dz) + fray + damp * (by >= 2 ? 0.16 : by == 1 ? 0.08 : 0);
                mossLine[c] = line(Math.min(0.9, w.moss * (0.4 + 0.9 * damp) * much));
                litterLine[c] = line(Math.min(0.9, w.litter * much));
                // In the damp spruce woods the grass is blue-green and moss bright on it: only the heart of a patch is
                // moss, and round it the needles and roots show, with moss creeping out over them.
                double heart = w == Wood.DAMP ? line(Math.min(0.9, 0.4 * w.moss * (0.4 + 0.9 * damp) * much)) : mossLine[c];
                Block floor = null;
                boolean snowy = over.getBlock() instanceof SnowLayerBlock || over.is(Blocks.SNOW_BLOCK);
                boolean rim = turf && mossy > mossLine[c] && mossy <= heart;
                if (turf && mossy > heart) {
                    floor = Blocks.MOSS_BLOCK;
                } else if (rim || turf && leaves > litterLine[c]) {
                    // Needles and rotted leaves, with the bare earth showing through more the drier it is.
                    double bare = w == Wood.DRY || w == Wood.OPEN ? 0.34 : 0.1 + 0.14 * (1 - damp);
                    // On a slope some of it washes off.
                    int k = (dx + 1) * 18 + dz + 1;
                    if (slope(h0, k) > 0.09) bare = Math.max(bare, w == Wood.DAMP ? 0.16 : 0.26);
                    double spot = 0.6 * bareAt.at(dx, dz) + 0.4 * r1;
                    // Before CLIMATE_RIFTS about half of its half steps stayed grass, and all of them by the moss: on a slope
                    // each contour was drawn over the brown floor in green. They are of bare earth, near the needles' brown.
                    boolean grass = grassSteps && SurfaceSlabs.halfStep(h0[k], h0[k - 1], h0[k + 18], h0[k + 1], h0[k - 18]) && (rim || 0.6 * bareAt.at(dx, dz) + 0.4 * r3 > 0.48);
                    if (!grass) floor = rim ? r2 < 0.1 ? Blocks.ROOTED_DIRT : Blocks.PODZOL : spot < bare * 0.8 + 0.06 ? r2 < 0.75 ? Blocks.COARSE_DIRT : Blocks.ROOTED_DIRT : Blocks.PODZOL;
                }
                if (floor != null) in[(dx + RIM) * WIDE + dz + RIM] = 1;
                else if (out.under[c] && ground.is(Blocks.GRASS_BLOCK)) floor = Blocks.DIRT;
                Column col = columns[c] = new Column();
                col.wood = w;
                col.damp = damp;
                col.much = much;
                col.r1 = r1;
                col.r2 = r2;
                col.r3 = r3;
                col.over = over;
                col.floor = floor;
                col.rim = rim;
                col.snowy = snowy;
            }
        }
        // The patches as they go on over the chunk's edge, by the wood at the edge itself: no block there is read.
        for (int dx = -RIM; dx < 16 + RIM; dx++) {
            for (int dz = -RIM; dz < 16 + RIM; dz++) {
                if (dx >= 0 && dx < 16 && dz >= 0 && dz < 16) continue;
                int c = Math.max(0, Math.min(15, dx)) * 16 + Math.max(0, Math.min(15, dz));
                if (columns[c] == null) continue;
                double fray = 0.09 * (SeedHash.rand01(SeedHash.mix(SeedHash.hash(seed, x0 + dx, z0 + dz, ROLLS) + 4)) - 0.5);
                if (litterAt.at(dx, dz) + fray > litterLine[c] || columns[c].wood.moss > 0 && mossAt.at(dx, dz) + fray > mossLine[c]) in[(dx + RIM) * WIDE + dz + RIM] = 1;
            }
        }
        int[] queue = new int[WIDE * WIDE], seen = new int[WIDE * WIDE];
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int c = dx * 16 + dz, t = out.ground[c], x = x0 + dx, z = z0 + dz;
                Column col = columns[c];
                if (col == null) continue;
                Wood w = col.wood;
                double damp = col.damp, much = col.much, r1 = col.r1, r2 = col.r2, r3 = col.r3;
                BlockState over = col.over;
                Block floor = col.floor;
                boolean snowy = col.snowy;
                int by = near[c];
                if (by == 0 && in[(dx + RIM) * WIDE + dz + RIM] == 1 && !wideEnough(in, dx, dz, queue, seen)) floor = null;
                if (floor != null) {
                    BlockState s = floor.defaultBlockState();
                    if (snowy && s.hasProperty(SnowyDirtBlock.SNOWY)) s = s.setValue(SnowyDirtBlock.SNOWY, true);
                    // One full block for another: no height map changes.
                    chunk.getSection(chunk.getSectionIndex(t)).setBlockState(dx, t & 15, dz, s);
                    litter++;
                }
                if (out.under[c] || snowy) continue;
                boolean empty = over.isAir();
                if (!empty && !over.is(Blocks.GRASS)) continue;
                // Ferns stand together, and by the logs and the stones.
                double ferns = fernsAt.at(dx, dz);
                double stand = w.fern * much * (ferns > 0.6 ? 3.2 : ferns > 0.54 ? 1.1 : 0.08) + (by > 0 ? 0.6 * w.fern * much : 0);
                if (r3 < stand) {
                    boolean tall = r2 < 0.28 * damp && t + 2 < chunk.getMaxBuildHeight() && chunk.getBlockState(at.set(x, t + 2, z)).isAir();
                    if (tall) {
                        chunk.setBlockState(at.set(x, t + 1, z), Blocks.LARGE_FERN.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.LOWER), false);
                        chunk.setBlockState(at.set(x, t + 2, z), Blocks.LARGE_FERN.defaultBlockState().setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER), false);
                    } else {
                        chunk.setBlockState(at.set(x, t + 1, z), Blocks.FERN.defaultBlockState(), false);
                    }
                    plants++;
                } else if (floor == Blocks.MOSS_BLOCK && r1 < 0.2 * damp || col.rim && floor != null && r1 < 0.45 * damp) {
                    // Only in a patch of moss and round it: a mat alone on the grass looks like a tile somebody laid.
                    out.want[c] = FloorPlan.MOSS;
                } else if (floor == Blocks.PODZOL && r1 < 0.009 * (0.3 + damp)) {
                    out.want[c] = r2 < 0.75 ? FloorPlan.BROWN : FloorPlan.RED;
                } else if ((w == Wood.DRY || w == Wood.OPEN) && floor != null && r1 < 0.03) {
                    out.want[c] = TWIGS;
                }
            }
        }
        LITTER.add(litter);
        PLANTS.add(plants);
        DRESS_NANOS.add(System.nanoTime() - t0);
        return out;
    }

    /** From 0 beside a chunk with a structure to 1 a dozen blocks off it. */
    public static double open(boolean[] built, int dx, int dz) {
        double least = 12;
        for (int k = 0; k < 9; k++) {
            if (!built[k]) continue;
            int cx = k / 3 - 1, cz = k % 3 - 1;
            double ax = cx < 0 ? dx + 1 : cx > 0 ? 16 - dx : 0, az = cz < 0 ? dz + 1 : cz > 0 ? 16 - dz : 0;
            least = Math.min(least, Math.hypot(ax, az));
        }
        return Math.max(0, (least - 1) / 11);
    }

    // ---------------------------------------------------------------- to the rest of the mod

    /** Whether a block is a log lying on its side. */
    public static boolean lying(BlockState s) {
        return s.hasProperty(RotatedPillarBlock.AXIS) && s.getValue(RotatedPillarBlock.AXIS) != Direction.Axis.Y && s.is(BlockTags.LOGS);
    }

    /** Whether the wood at the foot of a column is a fallen log or a stump, not a trunk; {@code over} is the column from its ground up. */
    public static boolean crownless(BlockState[] over) {
        if (lying(over[0])) return true;
        for (int i = 1; i < 4; i++) {
            if (i >= over.length || over[i].isAir() || over[i].is(Blocks.MOSS_CARPET) || over[i].is(Blocks.SNOW)) return true;
            if (!over[i].is(BlockTags.LOGS)) return false;
        }
        return false;
    }

    /** The most blocks one of the stones stands over the ground. */
    private static final int STONE_MOST = 4;

    /**
     * Takes a wood's own stone off a column of the running world whose ground was read as {@code g}, for something about
     * to be built there: up to a few blocks of loose stone, some of it cobble, straight on earth, none placed by a
     * player and no structure in the chunk.
     *
     * @return the ground under it, or {@code g} where there is none
     */
    public static int unstone(ServerLevel level, int x, int g, int z) {
        if (g == Integer.MIN_VALUE) return g;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int y = g;
        boolean cobble = false;
        for (; g - y < STONE_MOST; y--) {
            BlockState s = level.getBlockState(at.set(x, y, z));
            boolean c = s.is(Blocks.MOSSY_COBBLESTONE) || s.is(Blocks.COBBLESTONE);
            if (!c && !s.is(Blocks.STONE) && !s.is(Blocks.ANDESITE)) break;
            if (PlayerBuilt.contains(level, at)) return g;
            cobble |= c;
        }
        if (y == g || !cobble || !level.getBlockState(at.set(x, y, z)).is(BlockTags.DIRT)) return g;
        // A stone's side is open to the air; scree let into a bank is the ground.
        var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (chunk == null || SurfaceSlabs.structureIn(chunk)) return g;
        for (int k = g; k > y; k--) level.setBlock(new BlockPos(x, k, z), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        TerrainProbe.dropUnheldAbove(level, new BlockPos(x, g, z), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        return y;
    }

    /** What has been laid and what it cost since it was last asked, as one line. */
    public static String summaryAndReset() {
        long n = CHUNKS.sumThenReset();
        if (n == 0) return "";
        double per = 1.0 / n;
        return String.format(java.util.Locale.ROOT, "; forest floor over %d chunks: %.2f things, %.1f blocks of them, %.1f columns of litter and %.1f plants a chunk;"
                        + " ms a chunk: %.3f working out squares, %.3f with laying them, %.3f dressing; %d squares kept",
                n, THINGS.sumThenReset() * per, BLOCKS.sumThenReset() * per, LITTER.sumThenReset() * per, PLANTS.sumThenReset() * per,
                CELL_NANOS.sumThenReset() * per / 1e6, LAY_NANOS.sumThenReset() * per / 1e6, DRESS_NANOS.sumThenReset() * per / 1e6, KNOWN.size());
    }
}
