// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.tree;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.jeladastudios.ftsgeology.worldgen.BareSummits;
import com.jeladastudios.ftsgeology.worldgen.Dolines;
import com.jeladastudios.ftsgeology.worldgen.ExplosionCraters;
import com.jeladastudios.ftsgeology.worldgen.GeothermalBasin;
import com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock;
import com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule;
import com.jeladastudios.ftsgeology.worldgen.relief.Dunes;
import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone;
import com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs;
import com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks;
import com.jeladastudios.ftsgeology.worldgen.terrain.AltitudeBelts;
import com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import com.jeladastudios.ftsgeology.worldgen.tree.TreeShape.Species;
import com.jeladastudios.ftsgeology.worldgen.tree.TreeStands.Stand;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraftforge.common.Tags;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * The big trees in the world (BIG_TREES): asks {@link TreeStands} where they may stand, looks at the ground there, and
 * writes each chunk's own columns of each tree's {@link TreeShape}.
 *
 * <h2>Why no chunk ever disagrees with its neighbour</h2>
 * A tree is as wide as three chunks can hold between them, and each chunk writes only its own columns of it. So every
 * question about a tree -- does it stand, how high is its foot, which shape -- is answered from the seed and the terrain's
 * functions alone, never from a block, and every chunk gets the one answer. The structures marked in the
 * chunks a crown touches are the only thing read of other chunks, and they were final long before.
 *
 * <h2>Whose trees</h2>
 * With Dynamic Trees installed a {@link Planter} is registered: the places stay these, and the
 * planter grows each tree of a species it knows as one of its own. A species it does not know is laid as a shape.
 */
public final class BigTrees {

    private BigTrees() {}

    /** Grows a tree some other way than as a ready shape: as one of Dynamic Trees' own. */
    public interface Planter {
        /** Whether it grows this species at all. */
        boolean grows(Species species);

        /**
         * Grows the tree whose trunk stands in the chunk being decorated; the foot is the first block over the ground.
         * May write as far as a game's tree feature may. False where it could not, and then nothing stands there.
         */
        boolean plant(WorldGenLevel level, Stand stand, BlockPos foot);
    }

    private static volatile Planter planter;

    /** Hands over the planter (see {@link Planter}), once, as the mods load. */
    public static void planter(Planter p) {
        planter = p;
        GeysersMod.LOGGER.info("Big trees: grown by {}", p == null ? "nobody" : p.getClass().getName());
    }

    /** A tree that stands: where, and the height of the first block of its trunk. */
    public record Spot(Stand stand, int y) {}

    private static final int NOWHERE = Integer.MIN_VALUE;
    private static final LongAdder TREES = new LongAdder(), REFUSED = new LongAdder(), BUILT_OVER = new LongAdder(),
            BLOCKS = new LongAdder();

    /** Whether the world has them: the relief world's overworld, made since the revision, with a share over nothing. */
    public static boolean on(ServerLevel level) {
        return WorldgenRevision.has(WorldgenRevision.BIG_TREES) && Relief.active() && level.dimension() == Level.OVERWORLD
                && GeologyWorld.isOwn(level) && !com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active()
                && (GeyserConfig.BIG_TREES.get() > 0 || GeyserConfig.AUTUMN_TREES.get() > 0);
    }

    // ---------------------------------------------------------------- where

    /** What the climate and the height of a place are to a species, from the seed alone. */
    static final class Country implements TreeStands.Land {
        private final Climate.Sampler sampler;
        private final int sea;
        private final double big = GeyserConfig.BIG_TREES.get(), autumn = GeyserConfig.AUTUMN_TREES.get();
        private final WoodStands woods;
        private final WoodLand land;

        /** {@code woods} where the woods that turn lie; null in a world that has none. */
        Country(Climate.Sampler sampler, int sea, WoodStands woods) {
            this.sampler = sampler;
            this.sea = sea;
            this.woods = woods;
            this.land = new WoodLand(sampler, sea);
        }

        @Override
        public double share(Species s) {
            return s.autumn() ? autumn : big;
        }

        @Override
        public boolean woods(Species s, int x0, int z0, int x1, int z1) {
            return woods != null && woods.near(land, kind(s), x0, z0, x1, z1);
        }

        private static WoodStands.Kind kind(Species s) {
            return s == Species.LARCH ? WoodStands.Kind.LARCH : WoodStands.Kind.AUTUMN;
        }

        /**
         * A wood's trees over it and its rim: close in it, thinning out where the forest round it takes over. Aspen and
         * maple share the autumn wood in patches as aspens grow, each patch one old root: more of them the drier it is.
         */
        @Override
        public double wood(Species s, int x, int z) {
            if (s != Species.LARCH) {
                if (aspen(ColumnClimate.warmth(sampler, x, z).humidity(), x, z) != (s == Species.ASPEN)) return 0;
            }
            double in = woods.at(land, kind(s), x, z);
            if (in <= 0.1) return 0;
            double close = Math.min(1, (in - 0.1) / 0.55);
            // A small opening now and then, where a tree came down.
            if (LeafHues.noise(x, z, 21, 0x0BE4L + kind(s).ordinal()) < 0.13) close *= 0.25;
            if (s != Species.LARCH) return close;
            // Up towards the tree line it thins as every forest does.
            ColumnClimate.At c = ColumnClimate.warmth(sampler, x, z);
            return close * up(c.yearAt(ReliefChunkGenerator.top(x, z), sea) + c.swing() + AltitudeBelts.waver(x, z), 9.2, 1.4);
        }

        @Override
        public double suits(Species s, int x, int z) {
            double bank = 1;
            if (s == Species.PLANE) {
                // By fresh water: three to twelve blocks from the edge of its bed.
                if (!RiverNetwork.ready()) return 0;
                RiverNetwork.At a = RiverNetwork.at(x, z);
                if (a.distance() == Double.MAX_VALUE || a.sunk()) return 0;
                double off = a.distance() - a.halfWidth();
                if (off < 3 || off > 12) return 0;
                int over = ReliefChunkGenerator.top(x, z) - (int) Math.floor(a.water());
                if (over < 0 || over > 4) return 0;
            }
            ColumnClimate.At c = ColumnClimate.warmth(sampler, x, z);
            double wet = c.humidity();
            // What the climate alone rules out needs no ground.
            switch (s) {
                case SEQUOIA -> bank = up(wet, 0.1, 0.1);
                case STONE_PINE -> bank = down(wet, 0.1, 0.1) * band(c.yearAtSea(), 13, 19, 1.5);
                case BAOBAB -> bank = up(c.temperature(), 0.35, 0.05);
                case LARCH -> bank = down(wet, WoodLand.LARCH_WET, 0.2);
                case ASPEN -> bank = down(wet, 0.05, 0.15);
                case MAPLE -> bank = up(wet, 0.0, 0.1);
                default -> { }
            }
            if (bank <= 0) return 0;
            int y = ReliefChunkGenerator.top(x, z);
            if (y <= sea) return 0;
            double year = c.yearAt(y, sea), summer = year + c.swing() + AltitudeBelts.waver(x, z);
            // No grove of evergreen giants in the woods that turn: those are their own trees alone.
            if ((s == Species.CEDAR || s == Species.SEQUOIA) && woods != null
                    && (woods.at(land, WoodStands.Kind.LARCH, x, z) > 0.1 || woods.at(land, WoodStands.Kind.AUTUMN, x, z) > 0.1)) return 0;
            return bank * switch (s) {
                case CEDAR -> band(year, 6, 12.5, 1.5) * up(summer, 11, 1);
                case SEQUOIA -> band(year, 7, 11, 1.5) * up(summer, 14, 1);
                case PLANE -> band(year, 10, 19, 1.5);
                case STONE_PINE -> y >= sea + 2 && y <= sea + 65 ? band(year, 13, 18, 1.5) : 0;
                case BAOBAB -> y < sea + 120 ? 1 : 0;
                // The last forest under the tree line, a little way into the open ground over it.
                case LARCH -> band(summer, 8.8, 12.4, 0.9);
                case ASPEN -> y >= sea + 12 ? band(summer, 13, 17.5, 1) : 0;
                case MAPLE -> band(year, 6, 12, 1.5) * up(summer, 14, 1);
            };
        }
    }

    /** Whether a place in an autumn wood is the aspens', the rest being the maples'. */
    static boolean aspen(double humidity, int x, int z) {
        double dry = 0.5 - 0.9 * humidity;
        return LeafHues.noise(x, z, 58, 0xA59E4L) * 0.75 + LeafHues.noise(x, z, 17, 0xA59E5L) * 0.25
                < 0.5 + 0.34 * Math.max(-1, Math.min(1, 2 * dry - 1));
    }

    /** 1 from {@code from} up, falling to 0 over {@code soft} under it. */
    static double up(double v, double from, double soft) {
        return Math.max(0, Math.min(1, 1 - (from - v) / soft));
    }

    /** 1 up to {@code to}, falling to 0 over {@code soft} past it. */
    static double down(double v, double to, double soft) {
        return Math.max(0, Math.min(1, 1 - (v - to) / soft));
    }

    static double band(double v, double from, double to, double soft) {
        return up(v, from, soft) * down(v, to, soft);
    }

    /** What was found at a trunk, kept: every chunk a crown reaches asks again. Of one world, by its seed and climate. */
    private static final ConcurrentHashMap<Long, Integer> KNOWN = new ConcurrentHashMap<>();
    private static volatile Object knownOf;
    private static volatile long knownSeed;
    private static volatile double knownShare;
    private static final int KEPT = 40_000;

    /** The trees that reach into a chunk, kept for the chunks beside it: the forest floor asks for them again. */
    private static final ConcurrentHashMap<Long, List<Spot>> OF_CHUNK = new ConcurrentHashMap<>();
    private static final int CHUNKS_KEPT = 8_000;

    /** The trees whose crown or roots reach into a chunk ({@link #reaching} over it), told once. */
    static List<Spot> ofChunk(ServerLevel level, int cx, int cz) {
        if (!on(level)) return List.of();
        fresh(level.getChunkSource().randomState().sampler(), Relief.seed());
        long key = ChunkPos.asLong(cx, cz);
        List<Spot> spots = OF_CHUNK.get(key);
        if (spots != null) return spots;
        spots = reaching(level, cx * 16, cz * 16, cx * 16 + 15, cz * 16 + 15);
        // As with the feet: the server's own thread may not know the rivers yet.
        if (!level.getServer().isSameThread()) {
            if (OF_CHUNK.size() > CHUNKS_KEPT) OF_CHUNK.clear();
            OF_CHUNK.put(key, spots);
        }
        return spots;
    }

    /** What is kept is of one world, one climate and one setting. */
    private static void fresh(Climate.Sampler sampler, long seed) {
        double share = GeyserConfig.BIG_TREES.get() * 1000 + GeyserConfig.AUTUMN_TREES.get();
        if (knownOf == sampler && knownSeed == seed && knownShare == share && KNOWN.size() <= KEPT) return;
        synchronized (KNOWN) {
            KNOWN.clear();
            OF_CHUNK.clear();
            knownOf = sampler;
            knownSeed = seed;
            knownShare = share;
        }
    }

    /**
     * The trees whose crown or roots reach into a box of blocks, best lot first; the same tree with the same answer
     * whatever box asks. Empty where the world has none.
     */
    public static List<Spot> reaching(ServerLevel level, int x0, int z0, int x1, int z1) {
        if (!on(level)) return List.of();
        Climate.Sampler sampler = level.getChunkSource().randomState().sampler();
        long seed = Relief.seed();
        fresh(sampler, seed);
        int sea = level.getSeaLevel(), r = TreeShape.MOST_REACH;
        List<Spot> out = new ArrayList<>();
        for (Stand s : TreeStands.in(seed, x0 - r, z0 - r, x1 + r, z1 + r, new Country(sampler, sea, woodsOf(level)))) {
            // Roots reach four blocks at most, a crown may reach less.
            int reach = Math.max(4, s.shape().reach);
            if (s.x() + reach < x0 || s.x() - reach > x1 || s.z() + reach < z0 || s.z() - reach > z1) continue;
            long key = (long) s.x() << 32 | s.z() & 0xFFFFFFFFL;
            Integer y = KNOWN.get(key);
            if (y == null) {
                y = foot(level, s, sampler, sea);
                // On the server's thread the ground away from a built tile is told without its rivers: not to be kept.
                if (!level.getServer().isSameThread()) KNOWN.put(key, y);
                if (y == NOWHERE) REFUSED.increment();
            }
            if (y != NOWHERE) out.add(new Spot(s, y));
        }
        return out;
    }

    /** Where the woods that turn lie in a level, from its biome source, so the trees stand where the biome is. */
    private static WoodStands woodsOf(ServerLevel level) {
        var source = com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource.of(level.getChunkSource().getGenerator().getBiomeSource());
        return source == null ? null : source.woods();
    }

    /** Whether a column is a river's own ground (LOOSE_RIVERS): its channel, an islet or a stone in it, or a bar at its side. */
    static boolean inBed(int x, int z) {
        if (!RiverNetwork.ready()) return false;
        RiverNetwork.At a = RiverNetwork.at(x, z);
        return a.distance() != Double.MAX_VALUE && !a.sunk() && !a.lake() && (a.inChannel() || a.strand() || a.bankBar());
    }

    /** The height of the first block of a trunk that may stand here, or {@link #NOWHERE}. */
    private static int foot(ServerLevel level, Stand s, Climate.Sampler sampler, int sea) {
        int x = s.x(), z = s.z(), top = ReliefChunkGenerator.top(x, z);
        if (top <= sea || SurfaceSlabs.wetOver(x, z, top, sea) || inBed(x, z)) return NOWHERE;
        Species kind = s.species();
        int steep = switch (kind) {
            case CEDAR -> 4;
            case BAOBAB -> 2;
            default -> 3;
        };
        TreeShape shape = s.shape();
        int low = top, high = top;
        for (int i = 0; i < shape.footX.length + 4; i++) {
            // The trunk's own columns, and the four beside its middle for a thin one.
            int k = i - shape.footX.length;
            int fx = x + (k < 0 ? TreeShape.turnX(shape.footX[i], shape.footZ[i], s.turn()) : k == 0 ? 1 : k == 1 ? -1 : 0);
            int fz = z + (k < 0 ? TreeShape.turnZ(shape.footX[i], shape.footZ[i], s.turn()) : k == 2 ? 1 : k == 3 ? -1 : 0);
            int t = ReliefChunkGenerator.top(fx, fz);
            low = Math.min(low, t);
            high = Math.max(high, t);
            if (high - low > steep || t <= sea || SurfaceSlabs.wetOver(fx, fz, t, sea) || inBed(fx, fz)) return NOWHERE;
        }
        // The biome from the source, not the chunk's: the far view asks here too, and both must get the one answer.
        Holder<Biome> biome = level.getChunkSource().getGenerator().getBiomeSource().getNoiseBiome(x >> 2, top + 1 >> 2, z >> 2, sampler);
        if (!lives(kind, biome)) return NOWHERE;
        if (GeyserConfig.LITHOLOGY.get() && !soil(kind, LithologyRule.surfaceKind(x, z, top))) return NOWHERE;
        return taken(level, x, z, top) ? NOWHERE : top + 1;
    }

    /** Whether something else has the ground at a place: a dune, a sinkhole, hot ground, a neck, a crater, a volcano. */
    static boolean taken(ServerLevel level, int x, int z, int top) {
        return Dunes.over(x, z, top) > 0 || Dolines.covering(x, z) != null
                || ReliefYellowstone.thermal(x, z) > 0 || ReliefYellowstone.thermalBasin(x, z) || ReliefYellowstone.reserved(x, z, 14)
                || ReliefYellowstone.valleyMeadow(x, z)
                || !VolcanicNecks.inBox(x - 3, z - 3, x + 3, z + 3).isEmpty()
                || ExplosionCraters.near(level, x, z, 5)
                || !VolcanoField.sitesInBox(level, x - 3, z - 3, x + 3, z + 3).isEmpty()
                || GeothermalBasin.hot(level, x, z);
    }

    private static final Set<String> BELTS = Set.of("montane_forest", "subalpine_forest", "treeline"),
            HILLS = Set.of("montane_forest", "subalpine_forest"), LOW = Set.of("montane_forest", "alluvial_plain");

    /** Whether a species lives in a biome: the climate has said yes already, this keeps it out of the wrong country. */
    static boolean lives(Species s, Holder<Biome> b) {
        if (b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_RIVER) || b.is(BiomeTags.IS_BADLANDS) || b.is(Tags.Biomes.IS_DESERT)
                || b.is(Tags.Biomes.IS_SWAMP) || b.is(BiomeTags.IS_JUNGLE) || b.is(Tags.Biomes.IS_MUSHROOM) || BareSummits.named(b)) return false;
        String own = b.unwrapKey().filter(k -> k.location().getNamespace().equals(GeysersMod.MODID)).map(k -> k.location().getPath()).orElse(null);
        boolean savanna = b.is(BiomeTags.IS_SAVANNA) || "rift_valley".equals(own);
        if (s == Species.BAOBAB) return savanna;
        boolean wood = b.is(BiomeTags.IS_FOREST) || b.is(BiomeTags.IS_TAIGA)
                || b.is(Biomes.WINDSWEPT_HILLS) || b.is(Biomes.WINDSWEPT_FOREST) || b.is(Biomes.MEADOW);
        return switch (s) {
            case LARCH -> own == null ? wood : BELTS.contains(own) || WoodStands.Kind.LARCH.key.equals(own);
            case ASPEN, MAPLE -> own == null ? wood && !savanna : HILLS.contains(own) || WoodStands.Kind.AUTUMN.key.equals(own);
            case CEDAR, SEQUOIA -> own == null ? wood && !savanna : HILLS.contains(own);
            case PLANE -> own == null ? !b.is(BiomeTags.IS_BEACH) && !b.is(Tags.Biomes.IS_SNOWY)
                    : LOW.contains(own) || WoodStands.Kind.AUTUMN.key.equals(own);
            case STONE_PINE -> own == null ? !savanna && !b.is(Tags.Biomes.IS_SNOWY) && !b.is(Tags.Biomes.IS_MOUNTAIN)
                    || b.is(BiomeTags.IS_BEACH) : LOW.contains(own);
            case BAOBAB -> savanna;
        };
    }

    /** Whether a species grows on the rock under the soil: lime for the cedar, anything but lime and lava for the sequoia. */
    static boolean soil(Species s, Rock r) {
        return switch (s) {
            case CEDAR -> r == Rock.CALCITE || r == Rock.MARBLE;
            case SEQUOIA -> r != Rock.CALCITE && r != Rock.MARBLE && r != Rock.BASALT && r != Rock.SMOOTH_BASALT && r != Rock.BLACKSTONE;
            case STONE_PINE -> r != Rock.BASALT && r != Rock.SMOOTH_BASALT && r != Rock.BLACKSTONE;
            default -> true;
        };
    }

    /** What the far view draws of one tree over one of its samples: the leaves, and the heights they lie between. */
    public interface Crowns {
        void crown(int i, int j, int from, int to, Species species);

        /**
         * One that stands as a cone (the larch): {@code from, to} are the whole tree's, its stem {@code ox, oz} blocks off
         * the sample, its lowest boughs {@code reach} blocks long.
         */
        default void cone(int i, int j, int from, int to, Species species, int ox, int oz, double reach) {
            crown(i, j, from, to, species);
        }
    }

    /**
     * The crowns over a square of samples {@code step} blocks apart, {@code n} a side from {@code x0, z0}, for the far
     * view: over each sample whose own square of blocks a crown covers well enough, the lowest and the highest leaf there.
     * The trees' own places and shapes, so a grove far off is the grove one walks into.
     */
    public static void crowns(ServerLevel level, int x0, int z0, int n, int step, Crowns out) {
        int r = TreeShape.MOST_REACH / step + 2, side = 2 * r + 1;
        int[] cover = new int[side * side], low = new int[side * side], high = new int[side * side];
        for (Spot spot : reaching(level, x0 - step, z0 - step, x0 + n * step, z0 + n * step)) {
            Stand s = spot.stand();
            TreeShape t = s.shape();
            java.util.Arrays.fill(cover, 0);
            java.util.Arrays.fill(low, Integer.MAX_VALUE);
            java.util.Arrays.fill(high, Integer.MIN_VALUE);
            int mi = Math.floorDiv(s.x() - x0 + step / 2, step), mj = Math.floorDiv(s.z() - z0 + step / 2, step);
            java.util.BitSet seen = new java.util.BitSet();
            for (int k = 0; k < t.x.length; k++) {
                if (TreeShape.isWood(t.part[k])) continue;
                int dx = TreeShape.turnX(t.x[k], t.z[k], s.turn()), dz = TreeShape.turnZ(t.x[k], t.z[k], s.turn());
                int c = (Math.floorDiv(s.x() + dx - x0 + step / 2, step) - mi + r) * side + Math.floorDiv(s.z() + dz - z0 + step / 2, step) - mj + r;
                int column = (dx + 32) * 64 + dz + 32;
                if (!seen.get(column)) {
                    seen.set(column);
                    cover[c]++;
                }
                low[c] = Math.min(low[c], t.y[k]);
                high[c] = Math.max(high[c], t.y[k]);
            }
            boolean cone = s.species() == Species.LARCH && WorldgenRevision.has(WorldgenRevision.TIERED_LARCH);
            int least = Integer.MAX_VALUE, most = Integer.MIN_VALUE;
            if (cone) {
                for (int c = 0; c < cover.length; c++) {
                    least = Math.min(least, low[c]);
                    most = Math.max(most, high[c]);
                }
            }
            for (int c = 0; c < cover.length; c++) {
                int i = mi + c / side - r, j = mj + c % side - r;
                // Half of the square and more, or the tree's own middle: a slim tree is never lost between samples. From a
                // third on, the woods of big trees stood a tenth closer far off than in the chunks.
                if (i < 0 || j < 0 || i >= n || j >= n || cover[c] == 0) continue;
                if (cone) {
                    // Every square with a quarter of it under the tree: the cone itself draws in from there.
                    if (cover[c] * 4 < step * step && (i != mi || j != mj)) continue;
                    out.cone(i, j, spot.y() + least, spot.y() + most + 1, s.species(), s.x() - x0 - i * step, s.z() - z0 - j * step,
                            Math.sqrt(seen.cardinality() / Math.PI));
                    continue;
                }
                if (cover[c] * 2 < step * step && (i != mi || j != mj)) continue;
                out.crown(i, j, spot.y() + low[c], spot.y() + high[c] + 1, s.species());
            }
        }
    }

    // ---------------------------------------------------------------- laying them

    /** Lays this chunk's columns of the big trees that reach it, at generation; how many blocks. */
    public static int generate(WorldGenLevel level, ChunkPos cp) {
        ServerLevel server = level.getLevel();
        if (!on(server)) return 0;
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        List<Spot> spots = ofChunk(server, cp.x, cp.z);
        if (spots.isEmpty()) return 0;
        ChunkAccess chunk = level.getChunk(cp.x, cp.z);
        Planter planter = BigTrees.planter;
        int laid = 0;
        for (Spot spot : spots) {
            Stand s = spot.stand();
            if (builtOver(level, s)) {
                if (at(cp, s)) BUILT_OVER.increment();
                continue;
            }
            if (at(cp, s)) TREES.increment();
            if (planter != null && planter.grows(s.species())) {
                if (at(cp, s) && planter.plant(level, s, new BlockPos(s.x(), spot.y(), s.z()))) laid++;
                continue;
            }
            laid += lay(new Chunk(chunk, at), spot, x0, z0);
        }
        BLOCKS.add(laid);
        return laid;
    }

    private static boolean at(ChunkPos cp, Stand s) {
        return s.x() >> 4 == cp.x && s.z() >> 4 == cp.z;
    }

    /**
     * Whether a village or any other structure on the surface reaches into a chunk the tree would touch. Such a chunk is
     * at most two from the one being decorated, and there its structures are marked (they are before its biomes).
     */
    private static boolean builtOver(WorldGenLevel level, Stand s) {
        int r = Math.max(4, s.shape().reach);
        for (int cx = s.x() - r >> 4; cx <= s.x() + r >> 4; cx++) {
            for (int cz = s.z() - r >> 4; cz <= s.z() + r >> 4; cz++) {
                ChunkAccess c = level.getChunk(cx, cz, ChunkStatus.STRUCTURE_REFERENCES, false);
                if (c != null && SurfaceSlabs.structureIn(c)) return true;
            }
        }
        return false;
    }

    /** What a tree is written into: a chunk being made, or a level. */
    private interface Ground {
        BlockState get(int x, int y, int z);

        void set(int x, int y, int z, BlockState s);
    }

    private record Chunk(ChunkAccess chunk, BlockPos.MutableBlockPos at) implements Ground {
        @Override
        public BlockState get(int x, int y, int z) {
            return chunk.getBlockState(at.set(x, y, z));
        }

        @Override
        public void set(int x, int y, int z, BlockState s) {
            chunk.setBlockState(at.set(x, y, z), s, false);
        }
    }

    /** One tree's blocks within a square of sixteen from {@code x0, z0}; how many were written. */
    private static int lay(Ground g, Spot spot, int x0, int z0) {
        Stand s = spot.stand();
        TreeShape t = s.shape();
        int turn = s.turn(), n = 0;
        for (int i = 0; i < t.x.length; i++) {
            int x = s.x() + TreeShape.turnX(t.x[i], t.z[i], turn), z = s.z() + TreeShape.turnZ(t.x[i], t.z[i], turn);
            if (x < x0 || x > x0 + 15 || z < z0 || z > z0 + 15) continue;
            if (put(g, x, spot.y() + t.y[i], z, TreeBlocks.state(s.species(), TreeShape.turnPart(t.part[i], turn), t.distance[i]))) n++;
        }
        BlockState wood = TreeBlocks.state(s.species(), TreeShape.WOOD_Y, 0);
        int[] m = {n};
        t.layRoots((dx, dz) -> top(s, dx, dz) + 1 - spot.y(), (dx, dy, dz) -> {
            int x = s.x() + TreeShape.turnX(dx, dz, turn), z = s.z() + TreeShape.turnZ(dx, dz, turn);
            if (x < x0 || x > x0 + 15 || z < z0 || z > z0 + 15) return;
            if (put(g, x, spot.y() + dy, z, wood)) m[0]++;
        });
        // The trunk stands on earth, not on grass, and goes on down where a cave opens under it. On the edge of a step in a
        // slope it goes down to the lower ground beside it: left on its own block of earth, it stood on a brown pedestal.
        for (int i = 0; i < t.footX.length; i++) {
            int x = s.x() + TreeShape.turnX(t.footX[i], t.footZ[i], turn), z = s.z() + TreeShape.turnZ(t.footX[i], t.footZ[i], turn);
            if (x < x0 || x > x0 + 15 || z < z0 || z > z0 + 15) continue;
            int y = ReliefChunkGenerator.top(x, z);
            BlockState under = g.get(x, y, z);
            if (under.is(Blocks.GRASS_BLOCK) || under.is(Blocks.PODZOL) || under.is(Blocks.MYCELIUM)) {
                g.set(x, y, z, Blocks.DIRT.defaultBlockState());
            }
            for (int d = 0, down = exposed(s, t.footX[i], t.footZ[i], y); d < down && g.get(x, y - d, z).is(net.minecraft.tags.BlockTags.DIRT); d++) {
                g.set(x, y - d, z, wood);
                m[0]++;
            }
            for (int d = 0; d < 8 && put(g, x, y - d, z, wood); d++) m[0]++;
        }
        return m[0];
    }

    /** How many blocks of the earth under a column of the trunk show beside it, where the ground steps down: 0 to 3. */
    private static int exposed(Stand s, int dx, int dz, int y) {
        int low = Math.min(Math.min(top(s, dx + 1, dz), top(s, dx - 1, dz)), Math.min(top(s, dx, dz + 1), top(s, dx, dz - 1)));
        return Math.max(0, Math.min(3, y - low));
    }

    private static int top(Stand s, int dx, int dz) {
        return ReliefChunkGenerator.top(s.x() + TreeShape.turnX(dx, dz, s.turn()), s.z() + TreeShape.turnZ(dx, dz, s.turn()));
    }

    /**
     * Writes one block if it may go there: wood into air, plants and leaves, a leaf into air and plants. Where two crowns
     * meet, wood beats a leaf, and of two leaves the one nearer its log counts: a leaf that thinks its log farther than
     * it is stays, one that thinks it nearer would rot when next looked at.
     */
    private static boolean put(Ground g, int x, int y, int z, BlockState s) {
        BlockState was = g.get(x, y, z);
        boolean leaf = s.getBlock() instanceof LeavesBlock;
        if (was.getBlock() instanceof LeavesBlock) {
            if (leaf) {
                int d = s.getValue(LeavesBlock.DISTANCE);
                if (d < was.getValue(LeavesBlock.DISTANCE)) g.set(x, y, z, was.setValue(LeavesBlock.DISTANCE, d));
                return false;
            }
        } else if (!was.isAir() && !(was.canBeReplaced() && was.getFluidState().isEmpty())) {
            return false;
        }
        g.set(x, y, z, s);
        return true;
    }

    // ---------------------------------------------------------------- by hand, and for a test

    /** Stands one tree on the ground at a place in the loaded world, whatever the climate; how many blocks, 0 for none. */
    public static int placeAt(ServerLevel level, Stand s, int ground) {
        TreeShape t = s.shape();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        if (planter != null && planter.grows(s.species())) return planter.plant(level, s, new BlockPos(s.x(), ground + 1, s.z())) ? 1 : 0;
        Ground g = new Ground() {
            @Override
            public BlockState get(int x, int y, int z) {
                return level.getBlockState(at.set(x, y, z));
            }

            @Override
            public void set(int x, int y, int z, BlockState b) {
                level.setBlock(at.set(x, y, z), b, 2 | 16);
            }
        };
        int n = 0;
        // The wood first: a leaf that is told of its neighbours finds its log there.
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < t.x.length; i++) {
                if (TreeShape.isWood(t.part[i]) != (pass == 0)) continue;
                int x = s.x() + TreeShape.turnX(t.x[i], t.z[i], s.turn()), z = s.z() + TreeShape.turnZ(t.x[i], t.z[i], s.turn());
                if (put(g, x, ground + 1 + t.y[i], z, TreeBlocks.state(s.species(), TreeShape.turnPart(t.part[i], s.turn()), t.distance[i]))) n++;
            }
        }
        BlockState wood = TreeBlocks.state(s.species(), TreeShape.WOOD_Y, 0);
        t.layRoots((dx, dz) -> {
            int x = s.x() + TreeShape.turnX(dx, dz, s.turn()), z = s.z() + TreeShape.turnZ(dx, dz, s.turn());
            int y = com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, x, z);
            return y == Integer.MIN_VALUE ? -9 : y - ground;
        }, (dx, dy, dz) -> put(g, s.x() + TreeShape.turnX(dx, dz, s.turn()), ground + 1 + dy, s.z() + TreeShape.turnZ(dx, dz, s.turn()), wood));
        return n;
    }

    /**
     * Counts the big trees whose trunk stands in a square of the world, by species and biome, and where the first few of
     * each are, without loading a chunk; structures are not known here. Heavy: off the server's thread.
     */
    public static List<String> census(ServerLevel level, int px, int pz, int half) {
        java.util.TreeMap<String, Integer> counts = new java.util.TreeMap<>();
        java.util.Map<Species, StringBuilder> first = new java.util.EnumMap<>(Species.class);
        int[] n = new int[Species.values().length];
        var source = level.getChunkSource().getGenerator().getBiomeSource();
        Climate.Sampler sampler = level.getChunkSource().randomState().sampler();
        long t0 = System.nanoTime();
        for (int x = px - half; x < px + half; x += 128) {
            for (int z = pz - half; z < pz + half; z += 128) {
                for (Spot s : reaching(level, x, z, x + 127, z + 127)) {
                    Stand a = s.stand();
                    if (a.x() < x || a.x() > x + 127 || a.z() < z || a.z() > z + 127) continue;
                    Holder<Biome> b = source.getNoiseBiome(a.x() >> 2, s.y() >> 2, a.z() >> 2, sampler);
                    String id = b.unwrapKey().map(k -> k.location().toString()).orElse("?");
                    counts.merge(a.species() + " " + id, 1, Integer::sum);
                    if (n[a.species().ordinal()]++ % 40 == 0) {
                        StringBuilder f = first.computeIfAbsent(a.species(), k -> new StringBuilder());
                        if (f.length() < 160) f.append(' ').append(a.x()).append(',').append(s.y()).append(',').append(a.z()).append(',').append(a.age().name().charAt(0));
                    }
                }
            }
        }
        List<String> out = new ArrayList<>();
        out.add(String.format(java.util.Locale.ROOT, "TREES %d blocks square round %d %d in %.1f s", half * 2, px, pz, (System.nanoTime() - t0) / 1e9));
        for (Species s : Species.values()) {
            out.add("TREES " + s + " " + n[s.ordinal()] + String.format(java.util.Locale.ROOT, " (%.1f a km2) at", n[s.ordinal()] / (4e-6 * half * half)) + first.getOrDefault(s, new StringBuilder()));
        }
        counts.forEach((k, v) -> out.add("TREES in " + k + " " + v));
        return out;
    }

    /** What has been laid since it was last asked, as one line. */
    public static String summaryAndReset() {
        return "big trees: " + TREES.sumThenReset() + " laid, " + BLOCKS.sumThenReset() + " blocks, " + REFUSED.sumThenReset()
                + " places refused by the ground, " + BUILT_OVER.sumThenReset() + " by a structure, " + KNOWN.size() + " kept";
    }
}
