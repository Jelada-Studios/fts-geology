// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.LongAdder;

/**
 * Broken rock on the relief world's mountains (round 367, with {@link WorldgenRevision#SURFACE_SLABS}): scree fanned
 * out at the foot of its cliffs, and boulders left lying in groups on its high ground. The relief ground is smooth in the
 * small: a cliff stood straight out of grass, and a mountain's meadow had nothing on it the ice had dropped.
 *
 * <p>Scree: a column whose ground lies {@link #CLIFF} or more blocks under one of its four neighbours' is a cliff's
 * foot. Its surface, and the surface of the columns within two blocks of it, is turned to gravel and to broken pieces
 * of the cliff's own rock, thinner with the distance from the foot. Only the surface block itself changes, never the
 * height: the slopes' half steps and every height read off the terrain stay as they were.</p>
 *
 * <p>Boulders: in mountain biomes, on high ground or by a cliff, groups of them ({@link #boulders}), one large and a few
 * small ones round it, from a single block to five across, mossy cobblestone, stone and andesite, let into the slope
 * they lie on ({@link #stands}); one chunk in twenty has any. Strewn singly over one chunk in five, a low meadow's as
 * well, they read as something thrown there. Each is laid wholly inside its chunk, on dry ground no steeper than a
 * mountain's slope.</p>
 *
 * <p>Both in the fill's own task, before the trees (the half steps come after them): the heights round a column come
 * from the fill's own and, past the chunk's edge, from the terrain's function ({@link ReliefChunkGenerator#top}),
 * never out of another chunk; the blocks it writes are its own chunk's. Not in a chunk a structure on the surface
 * reaches into (those that keep under ground do not count, {@link SurfaceSlabs#structureIn}), nor under water.</p>
 */
public final class Scree {

    private Scree() {}

    /** A step this high or higher to a four-neighbour is a cliff; its foot gets the scree. */
    public static final int CLIFF = 2;
    /** How far from a cliff's foot the scree fans out, in blocks. */
    public static final int REACH = 2;
    /** The share of the columns at each distance from the foot (0, 1, 2) that are turned. */
    private static final double[] SHARE = {0.7, 0.35, 0.12};

    /** The share of the columns {@code d} blocks from a cliff's foot that are turned (the far view draws them too). */
    public static double share(int d) {
        return SHARE[d];
    }
    /** A side of the squares a group of boulders lies in, one group at most to each, in chunks; and the share that hold one. */
    static final int GROUP = 8;
    static final double GROUP_CHANCE = 0.6;
    /** How far from a group's middle its boulders lie, and how many there are, at least and at most. */
    private static final int GROUP_REACH = 26, GROUP_LEAST = 4, GROUP_MOST = 9;
    /** The ground's height from which a mountain biome's ground is high enough for boulders of its own: a mountain's, not a meadow's by the shore. */
    static final int HIGH = 190;
    /** How many cliff feet a lower chunk has in it for its ground to count as rocky. */
    static final int ROCKY = 3;

    /** One boulder by the dice: its middle in the chunk's own columns, and its radius. */
    public record Boulder(int x, int z, double r) {
        public int reach() {
            return (int) Math.ceil(r);
        }
    }

    private static final Boulder[] NO_BOULDERS = {};

    /**
     * The boulders the dice lay in a chunk, before the ground is asked: those of its square's group that fall in it, a
     * large one at the group's middle and smaller ones strewn round it, closer in than far out. The far view asks the same.
     */
    public static Boulder[] boulders(long seed, int cx, int cz) {
        int gx = Math.floorDiv(cx, GROUP), gz = Math.floorDiv(cz, GROUP);
        if (hash(seed, gx, gz, 3) >= GROUP_CHANCE) return NO_BOULDERS;
        int span = GROUP * 16 - 2 * GROUP_REACH - 8;
        int mx = GROUP_REACH + 4 + (int) (hash(seed, gx, gz, 4) * span) - (cx - gx * GROUP) * 16;
        int mz = GROUP_REACH + 4 + (int) (hash(seed, gx, gz, 5) * span) - (cz - gz * GROUP) * 16;
        if (mx < -GROUP_REACH || mx > 15 + GROUP_REACH || mz < -GROUP_REACH || mz > 15 + GROUP_REACH) return NO_BOULDERS;
        int n = GROUP_LEAST + (int) (hash(seed, gx, gz, 6) * (GROUP_MOST - GROUP_LEAST + 1));
        java.util.List<Boulder> in = new java.util.ArrayList<>();
        for (int k = 0; k < n; k++) {
            double away = k == 0 ? 0.0 : 4.0 + (GROUP_REACH - 4.0) * Math.pow(hash(seed, gx + k, gz, 20 + k), 1.3);
            double turn = hash(seed, gx, gz + k, 40 + k) * Math.PI * 2;
            int x = mx + (int) Math.round(away * Math.cos(turn)), z = mz + (int) Math.round(away * Math.sin(turn));
            if (x < 0 || x > 15 || z < 0 || z > 15) continue;
            double roll = hash(seed, gx + k, gz - k, 60 + k);
            Boulder b = new Boulder(0, 0, k == 0 ? 1.6 + 0.6 * roll : 0.7 + 1.1 * roll * roll);
            // Wholly in its own chunk.
            in.add(new Boulder(Math.max(b.reach(), Math.min(15 - b.reach(), x)), Math.max(b.reach(), Math.min(15 - b.reach(), z)), b.r()));
        }
        return in.toArray(NO_BOULDERS);
    }

    /** How many blocks a boulder stands over a column {@code ox, oz} off its middle, 0 for none; its outline is broken, never a cross. */
    public static int tall(long seed, int x, int z, int ox, int oz, double r) {
        double d2 = ox * ox + oz * oz;
        if (d2 > r * r + 0.5 || d2 > 0 && d2 > (r - 0.4) * (r - 0.4) && hash(seed, x, z, 19) < 0.35) return 0;
        return Math.max(1, (int) Math.round((r + 0.6) * (1 - Math.sqrt(d2) / (r + 0.8)) + hash(seed, x, z, 7) * 0.6));
    }

    /**
     * How many blocks a boulder stands over a column's own ground at {@code t}, its middle's ground being at {@code t0}: it
     * sits in a slope and does not run down it as a rug would, so its lower side stands out by a block and its upper one
     * is let in.
     */
    public static int stands(long seed, int x, int z, int ox, int oz, double r, int t0, int t) {
        int h = tall(seed, x, z, ox, oz, r);
        return h == 0 ? 0 : Math.max(0, h + Math.min(1, (int) Math.round(0.35 * (t0 - t))));
    }

    /** The most a column under a boulder may lie over or under its middle's: a mountain's slope, not a cliff. */
    public static int slope(int reach) {
        return 1 + reach / 2;
    }

    /** Whether boulders lie on ground at this height in a chunk with so many cliff feet: high ground, or rocky. */
    public static boolean bearsBoulders(int t, int feet) {
        return t >= HIGH || feet >= ROCKY;
    }

    private static final LongAdder CHUNKS = new LongAdder(), SCREE = new LongAdder(), BOULDERS = new LongAdder(),
            BOULDER_BLOCKS = new LongAdder(), NANOS = new LongAdder();

    private static volatile Set<Block> rocks;

    /** The ground the scree lies on: the bare rock, grass and dirt; not sand, snow, ice, or a lava field. */
    public static Set<Block> rocks() {
        Set<Block> s = rocks;
        if (s != null) return s;
        s = new HashSet<>();
        for (Block b : new Block[] {Blocks.STONE, Blocks.ANDESITE, Blocks.DIORITE, Blocks.GRANITE, Blocks.TUFF, Blocks.CALCITE,
                Blocks.DEEPSLATE, Blocks.COBBLESTONE, Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.PODZOL,
                ModBlocks.RHYOLITE.get(), ModBlocks.GABBRO.get(), ModBlocks.PERIDOTITE.get(), ModBlocks.SERPENTINITE.get(),
                ModBlocks.SCHIST.get(), ModBlocks.GNEISS.get(), ModBlocks.SLATE.get(), ModBlocks.MARBLE.get(),
                ModBlocks.QUARTZITE.get(), ModBlocks.SHALE.get(), ModBlocks.CHERT.get()}) {
            s.add(b);
        }
        rocks = s;
        return s;
    }

    /** A number in [0, 1) from the world's seed, a place and a purpose: the same wherever and whenever it is asked. */
    public static double hash(long seed, int x, int z, int salt) {
        long h = seed ^ 0x5DEECE66DL * (salt + 1);
        h ^= (long) x * 0x9E3779B97F4A7C15L;
        h = Long.rotateLeft(h, 29) ^ (long) z * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return (h >>> 11) * 0x1.0p-53;
    }

    /**
     * The distance in blocks (0 to {@link #REACH}) from each of the chunk's columns to the nearest cliff foot whose
     * ground is not more than a block under the column's own, or -1 for none within reach. {@code g} is the ground over the chunk and a ring {@code REACH + 1} wide round it, row
     * length {@code 16 + 2 * (REACH + 1)}, index {@code (dx + ring) * side + dz + ring}.
     */
    public static int[] footDistance(int[] g) {
        int ring = REACH + 1, side = 16 + 2 * ring;
        boolean[] foot = new boolean[side * side];
        for (int i = 1; i < side - 1; i++) {
            for (int j = 1; j < side - 1; j++) {
                int t = g[i * side + j];
                int up = Math.max(Math.max(g[(i - 1) * side + j], g[(i + 1) * side + j]),
                        Math.max(g[i * side + j - 1], g[i * side + j + 1]));
                foot[i * side + j] = up - t >= CLIFF;
            }
        }
        int[] out = new int[256];
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int best = -1, t = g[(dx + ring) * side + dz + ring];
                for (int ox = -REACH; ox <= REACH; ox++) {
                    for (int oz = -REACH; oz <= REACH; oz++) {
                        int d = Math.max(Math.abs(ox), Math.abs(oz));
                        if (best >= 0 && d >= best) continue;
                        int f = (dx + ring + ox) * side + dz + ring + oz;
                        // Fanned out below the foot, not up over the cliff's top.
                        if (foot[f] && t <= g[f] + 1) best = d;
                    }
                }
                out[dx * 16 + dz] = best;
            }
        }
        return out;
    }

    /** Lays the scree and the boulders in a chunk the relief fill has just built ({@code top} as the fill set it). */
    public static void lay(ChunkAccess chunk, int[] top, boolean structure) {
        if (!WorldgenRevision.has(WorldgenRevision.SURFACE_SLABS)) return;
        long t0 = System.nanoTime();
        CHUNKS.increment();
        if (structure) {
            NANOS.add(System.nanoTime() - t0);
            return;
        }
        long seed = Relief.seed();
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        int minY = chunk.getMinBuildHeight(), maxY = chunk.getMaxBuildHeight() - 5;
        int ring = REACH + 1, side = 16 + 2 * ring;
        int[] g = new int[side * side];
        for (int i = 0; i < side; i++) {
            for (int j = 0; j < side; j++) {
                int dx = i - ring, dz = j - ring;
                g[i * side + j] = dx >= 0 && dx < 16 && dz >= 0 && dz < 16 ? top[dx * 16 + dz]
                        : ReliefChunkGenerator.top(minX + dx, minZ + dz);
            }
        }
        int[] dist = footDistance(g);
        Set<Block> rocks = rocks();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int scree = 0;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int d = dist[dx * 16 + dz], t = top[dx * 16 + dz];
                if (d < 0 || t < minY || t > maxY) continue;
                int x = minX + dx, z = minZ + dz;
                if (hash(seed, x, z, 1) >= SHARE[d]) continue;
                BlockState ground = chunk.getBlockState(at.set(x, t, z));
                if (!rocks.contains(ground.getBlock())) continue;
                if (!chunk.getBlockState(at.set(x, t + 1, z)).isAir()) continue;
                set(chunk, x, t, z, piece(ground, hash(seed, x, z, 2)));
                scree++;
            }
        }
        SCREE.add(scree);
        Boulder[] boulders = boulders(seed, chunk.getPos().x, chunk.getPos().z);
        if (boulders.length > 0) {
            int feet = 0;
            for (int d : dist) if (d == 0) feet++;
            for (Boulder b : boulders) boulder(chunk, top, b, feet, seed, minX, minZ, minY, maxY, at);
        }
        NANOS.add(System.nanoTime() - t0);
    }

    /** What a piece of scree is: gravel, or the rock broken (stone to cobblestone, the mod's rocks themselves). */
    private static BlockState piece(BlockState ground, double roll) {
        if (roll < 0.45) return Blocks.GRAVEL.defaultBlockState();
        Block b = ground.getBlock();
        boolean soil = b == Blocks.GRASS_BLOCK || b == Blocks.DIRT || b == Blocks.COARSE_DIRT || b == Blocks.PODZOL;
        if (soil || b == Blocks.STONE || b == Blocks.DEEPSLATE || b == Blocks.COBBLESTONE) {
            return roll < 0.8 ? Blocks.COBBLESTONE.defaultBlockState() : Blocks.ANDESITE.defaultBlockState();
        }
        return roll < 0.75 ? ground : Blocks.COBBLESTONE.defaultBlockState();
    }

    /** Whether a volcanic arc's mountains stand here under whatever biome their climate gives them (LOOSE_BORDERS). */
    public static boolean arc(int x, int z) {
        return WorldgenRevision.has(WorldgenRevision.LOOSE_BORDERS)
                && com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles.roleAt(x, z)
                == com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles.Role.VOLCANIC_HIGHLAND;
    }

    /** One boulder in a mountain chunk, where the ground lets it lie. */
    private static void boulder(ChunkAccess chunk, int[] top, Boulder b, int feet, long seed, int minX, int minZ, int minY,
                                int maxY, BlockPos.MutableBlockPos at) {
        int bx = b.x(), bz = b.z(), t0 = top[bx * 16 + bz];
        if (t0 < minY || t0 > maxY || !bearsBoulders(t0, feet)) return;
        at.set(minX + bx, t0 + 1, minZ + bz);
        if (!chunk.getNoiseBiome(at.getX() >> 2, at.getY() >> 2, at.getZ() >> 2).is(BiomeTags.IS_MOUNTAIN)
                && !arc(at.getX(), at.getZ())) return;
        double r = b.r();
        int reach = b.reach();
        for (int ox = -reach; ox <= reach; ox++) {
            for (int oz = -reach; oz <= reach; oz++) {
                if (ox * ox + oz * oz > r * r + 0.5) continue;
                int t = top[(bx + ox) * 16 + bz + oz];
                if (Math.abs(t - t0) > slope(reach)) return;
                BlockState ground = chunk.getBlockState(at.set(minX + bx + ox, t, minZ + bz + oz));
                if (ground.isAir() || !ground.getFluidState().isEmpty() || ground.is(Blocks.BASALT) || ground.is(Blocks.BLACKSTONE)
                        || ground.is(Blocks.ICE) || ground.is(Blocks.PACKED_ICE) || ground.is(Blocks.BLUE_ICE)) return;
                if (!chunk.getBlockState(at.set(minX + bx + ox, t + 1, minZ + bz + oz)).isAir()) return;
                if (!chunk.getFluidState(at.set(minX + bx + ox, t, minZ + bz + oz)).isEmpty()) return;
            }
        }
        int laid = 0;
        for (int ox = -reach; ox <= reach; ox++) {
            for (int oz = -reach; oz <= reach; oz++) {
                int x = minX + bx + ox, z = minZ + bz + oz, t = top[(bx + ox) * 16 + bz + oz];
                int h = stands(seed, x, z, ox, oz, r, t0, t);
                for (int k = 1; k <= h; k++) {
                    double roll = hash(seed, x, z, 8 + k);
                    BlockState rock = roll < 0.4 ? Blocks.MOSSY_COBBLESTONE.defaultBlockState()
                            : roll < 0.7 ? Blocks.STONE.defaultBlockState()
                            : roll < 0.9 ? Blocks.ANDESITE.defaultBlockState() : Blocks.COBBLESTONE.defaultBlockState();
                    set(chunk, x, t + k, z, rock);
                    laid++;
                }
            }
        }
        BOULDERS.increment();
        BOULDER_BLOCKS.add(laid);
    }

    private static void set(ChunkAccess chunk, int x, int y, int z, BlockState state) {
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
        section.setBlockState(x & 15, y & 15, z & 15, state, false);
    }

    /** What the scree and the boulders cost and laid since the last asking (/geology debug cost), started again. */
    public static String summaryAndReset() {
        long n = CHUNKS.sum();
        if (n == 0) return "";
        String s = String.format(java.util.Locale.ROOT,
                "; scree: %.2f columns a chunk, %d boulders (%d blocks) in %d chunks, %.3f ms a chunk",
                SCREE.sum() / (double) n, BOULDERS.sum(), BOULDER_BLOCKS.sum(), n, NANOS.sum() / 1e6 / n);
        CHUNKS.reset();
        SCREE.reset();
        BOULDERS.reset();
        BOULDER_BLOCKS.reset();
        NANOS.reset();
        return s;
    }
}
