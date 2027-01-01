// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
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
 * The named mountains' steep faces in their own rock (round 184, {@link WorldgenRevision#SHARP_LANDMARKS}). Laid in
 * the belt's rocks, their faces came out in light stone, marble and quartzite, and under a staircase of snow besides:
 * nothing like the dark pyramids that make them known. Over the share of each mountain's height its rock holds, every
 * face of single steps or steeper takes that rock in patches:
 * <ul>
 * <li>the Matterhorn's upper pyramid, the dark gneiss of the Dent Blanche nappe;</li>
 * <li>Everest's summit pyramid, grey Qomolangma limestone, the pale Yellow Band under it, dark schist and gneiss
 * below;</li>
 * <li>K2, dark gneiss from its middle up.</li>
 * </ul>
 */
public final class LandmarkFaces {

    private LandmarkFaces() {}

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** Rise over run from which a face counts (as the snow's patches start, see SteepSnow). */
    private static final double FACE = 0.7;
    /** How deep under a face's top the rock is laid: the sides of its steps show that much. */
    private static final int MOST_DEEP = 4;

    private static final LongAdder FACES = new LongAdder();

    public static void generate(WorldGenLevel level, ChunkPos cp) {
        if (!WorldgenRevision.has(WorldgenRevision.SHARP_LANDMARKS) || !DemLibrary.landmarksReady()) return;
        if (!GeologyWorld.isOwn(level.getLevel())) return;
        long seed = TerrainContext.seed();
        GeologyParams p = TerrainContext.params();
        boolean relief = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
        if (!relief && p.horizontal() < 1.5) return;
        LandmarkSites.Site site = LandmarkSites.near(seed, p, cp.getMiddleBlockX(), cp.getMiddleBlockZ());
        if (site == null) return;
        int which = site.which();
        double mpb = relief ? com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.METRES_PER_BLOCK
                : TerrainFields.METRES_PER_BLOCK / p.horizontal();
        double halfAlong = DemLibrary.landmarkHalfAlong(which), halfAcross = DemLibrary.landmarkHalfAcross(which);
        double c = Math.cos(site.bearing()), sn = Math.sin(site.bearing());
        // Is any of the chunk on the crop at all.
        double cdx = (cp.getMiddleBlockX() - site.x()) * mpb, cdz = (cp.getMiddleBlockZ() - site.z()) * mpb;
        double reach = 12 * mpb;
        if (Math.abs(cdx * c + cdz * sn) > halfAlong + reach || Math.abs(-cdx * sn + cdz * c) > halfAcross + reach) return;
        double peak = DemLibrary.landmarkPeak(which);
        if (!(peak > 0)) return;
        // The terrain's own heights, a block round the chunk too: the same whatever order the chunks are decorated in.
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ();
        // From EDGE_FREE on the ring round the chunk is read off the terrain itself (EdgeHeights): the next chunk's height
        // map said what it said in the state that chunk was in, and edge rows took the face's rock as lines in the snow.
        int[][] wg = new int[18][18];
        for (int i = 0; i < 18; i++) {
            for (int k = 0; k < 18; k++) wg[i][k] = EdgeHeights.wg(level, cp.x, cp.z, x0 + i - 1, z0 + k - 1);
        }
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = x0 + dx, z = z0 + dz;
                double ex = (x - site.x()) * mpb, ez = (z - site.z()) * mpb;
                double along = ex * c + ez * sn, across = -ex * sn + ez * c;
                double share = DemLibrary.landmark(which, along, across) / peak;
                if (!shows(which, share, x, z)) continue;
                int h = wg[dx + 1][dz + 1];
                int hE = wg[dx + 2][dz + 1], hW = wg[dx][dz + 1], hS = wg[dx + 1][dz + 2], hN = wg[dx + 1][dz];
                int drop = Math.max(Math.max(h - hE, h - hW), Math.max(h - hS, h - hN));
                double gx = (hE - hW) / 2.0, gz = (hS - hN) / 2.0;
                if (drop < 2 && Math.sqrt(gx * gx + gz * gz) < FACE) continue;
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
                int deep = Math.min(MOST_DEEP, Math.max(1, drop) + 1);
                for (int k = 0; k < deep; k++) {
                    BlockState s = level.getBlockState(at.set(x, top - k, z));
                    // Soil does not hold on a face this steep this high: the turf the belt's surface gave it goes too.
                    boolean soil = s.is(BlockTags.DIRT) || s.is(Blocks.GRAVEL);
                    if (!soil && !s.is(BlockTags.BASE_STONE_OVERWORLD) || EruptionHandler.isWorked(s)) break;
                    level.setBlock(at, rock(which, share, x, top - k, z), FLAGS);
                }
                FACES.increment();
            }
        }
    }

    /** From what share of each mountain's height its own rock shows: Everest, K2, the Matterhorn. */
    private static final double[] FROM = {0.45, 0.35, 0.5};
    /**
     * The lower edge of a mountain's own rock (FACE_EDGES): how far it wanders either way, and over how much of the
     * mountain's height the rock thins out across it, both as shares of the height. The edge stood at one share of the
     * height all round the mountain, which is one height: seen from a kilometre off, a ruled line across its faces,
     * the dark rock over it and the belt's pale beds under it. On Everest a hundredth of the height is some six blocks:
     * the edge wanders some thirty blocks up and down and the rock thins out over some sixty.
     */
    static final double EDGE_WANDER = 0.05, EDGE_FADE = 0.10;

    /** Whether a face at this column, at this share of its mountain's height, shows the mountain's own rock. */
    static boolean shows(int which, double share, int x, int z) {
        // Before FACE_EDGES: everything from the mountain's share up (written as it was, for a share that is no number).
        if (!WorldgenRevision.has(WorldgenRevision.FACE_EDGES)) return !(share < FROM[which]);
        return shows(share - FROM[which], value(x, z, 72.0, 0x1A2L), value(x, z, 19.0, 0x1A3L), value(x, z, 9.0, 0x1A4L),
                SeedHash.rand01(SeedHash.hash(0x1A5L, x, z, 0L)));
    }

    /**
     * The ragged edge itself: {@code over} the share of the height over the mountain's own (FROM), the four others
     * noise from 0 to 1 (a long wave and a short one that move the edge, a patch some nine blocks across and a grain a
     * block across that thin the rock out). Below the fade nothing, above it everything; across it more and more of
     * the patches as the face climbs, so the dark rock comes down the face in tongues and ends in scraps. Pure.
     */
    static boolean shows(double over, double longWave, double shortWave, double patch, double grain) {
        double edge = EDGE_WANDER * (0.65 * (2 * longWave - 1) + 0.35 * (2 * shortWave - 1));
        double t = (over - edge) / EDGE_FADE + 0.5;
        if (!(t > 0)) return false;
        if (t >= 1) return true;
        return 0.7 * patch + 0.3 * grain < t * t * (3 - 2 * t);
    }

    /**
     * The rock a named mountain's face shows at a column that rises {@code tan} over run, for the terrain map's far
     * view (FAR_VIEW); null where none of its own does. The map drew every named face white or grey stone, and the
     * dark pyramids only came out where the chunks were made.
     */
    public static BlockState mapRock(int x, int z, double tan) {
        if (tan < FACE || !WorldgenRevision.has(WorldgenRevision.SHARP_LANDMARKS) || !DemLibrary.landmarksReady()) return null;
        long seed = TerrainContext.seed();
        GeologyParams p = TerrainContext.params();
        boolean relief = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
        if (!relief && p.horizontal() < 1.5) return null;
        LandmarkSites.Site site = LandmarkSites.near(seed, p, x, z);
        if (site == null) return null;
        int which = site.which();
        double peak = DemLibrary.landmarkPeak(which);
        if (!(peak > 0)) return null;
        double mpb = relief ? com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.METRES_PER_BLOCK
                : TerrainFields.METRES_PER_BLOCK / p.horizontal();
        double c = Math.cos(site.bearing()), sn = Math.sin(site.bearing());
        double ex = (x - site.x()) * mpb, ez = (z - site.z()) * mpb;
        double along = ex * c + ez * sn, across = -ex * sn + ez * c;
        if (Math.abs(along) > DemLibrary.landmarkHalfAlong(which) || Math.abs(across) > DemLibrary.landmarkHalfAcross(which)) return null;
        double share = DemLibrary.landmark(which, along, across) / peak;
        return shows(which, share, x, z) ? rock(which, share, x, 0, z) : null;
    }

    /** The rock of a mountain at a share of its height, chosen in patches a few blocks across. */
    private static BlockState rock(int which, double share, int x, int y, int z) {
        double n = 0.6 * value(x, z, 5.0, 0x1A0L) + 0.4 * SeedHash.rand01(SeedHash.hash(0x1A1L, x, y, z));
        if (which == 0) {
            // Everest: the summit pyramid's grey limestone; under it the Yellow Band, a thin pale stripe of marble and
            // limestone some two hundred metres thick (8,400-8,600 m), not a third of the pyramid; the dark rock below.
            if (share >= 0.95) return n < 0.45 ? Blocks.STONE.defaultBlockState() : n < 0.75 ? Blocks.ANDESITE.defaultBlockState()
                    : Blocks.TUFF.defaultBlockState();
            if (share >= 0.91) return n < 0.4 ? Blocks.SANDSTONE.defaultBlockState() : n < 0.6 ? ModBlocks.MARBLE.get().defaultBlockState()
                    : n < 0.85 ? Blocks.ANDESITE.defaultBlockState() : Blocks.STONE.defaultBlockState();
        }
        // The dark gneiss of the Matterhorn's pyramid and of K2, and Everest's lower faces.
        return n < 0.45 ? Blocks.DEEPSLATE.defaultBlockState() : n < 0.75 ? ModBlocks.GNEISS.get().defaultBlockState()
                : n < 0.9 ? Blocks.TUFF.defaultBlockState() : ModBlocks.SCHIST.get().defaultBlockState();
    }

    private static double value(int x, int z, double scale, long salt) {
        double fx = x / scale, fz = z / scale;
        int x0 = (int) Math.floor(fx), z0 = (int) Math.floor(fz);
        double tx = fx - x0, tz = fz - z0;
        tx = tx * tx * (3 - 2 * tx);
        tz = tz * tz * (3 - 2 * tz);
        double a = SeedHash.rand01(SeedHash.hash(salt, x0, z0, 0L)), b = SeedHash.rand01(SeedHash.hash(salt, x0 + 1, z0, 0L));
        double cc = SeedHash.rand01(SeedHash.hash(salt, x0, z0 + 1, 0L)), d = SeedHash.rand01(SeedHash.hash(salt, x0 + 1, z0 + 1, 0L));
        double top = a + (b - a) * tx, bottom = cc + (d - cc) * tx;
        return top + (bottom - top) * tz;
    }

    /** Face columns laid so far, for a test to read. */
    public static long faces() {
        return FACES.sum();
    }
}
