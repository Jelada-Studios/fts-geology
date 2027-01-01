// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.HotspotSigns;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.levelgen.GenerationStep;

/**
 * The caves under Yellowstone's caldera (CALDERA_CAVES): hydrothermal ones. A cave there was any cave, cold grey stone
 * over a magma lens. The rock of a cave's floor, walls and roof is dressed by how hot the place is, hotter with depth
 * and nearer the lens: where it is warm, sinter and travertine laid down on the floor; hotter, the rock bleached, its
 * roof and walls crusted with sulphur, mud boiling in the floor; and just over the lens steam chimneys and a floor of
 * cooling crust.
 *
 * <p>Only the blocks beside the air the carvers cut are touched, found from the chunk's own carving mask (no scan of
 * the chunk), and only the land's own rock among them: never an ore, a fluid or anything with a block entity. Nothing
 * of the next chunk is read or written: a wall across the chunk's edge is that chunk's own cells' to dress.</p>
 */
public final class CalderaCaves {

    private CalderaCaves() {}

    private static final long SALT = 0x0CA17DEC0L;
    /** How deep under the ground the dressing starts, and the depth at which depth alone has done all it does. */
    static final int LEAST_DEPTH = 6;
    static final double FULL_DEPTH = 80;
    /** How near over the magma lens its heat is felt, blocks, and how near it the floor is crust. */
    static final double LENS_REACH = 30, CRUST_REACH = 8;
    /** What an upflow zone at its full strength adds: a cave in one is hot at any depth. */
    static final double UPFLOW_HEAT = 0.45;
    /** The heat a band starts at. */
    static final double WARM = 0.20, HOT = 0.40, STEAMING = 0.65;
    /** The most blocks of each kind a chunk is given, so no cave is a solid lining of one mineral. */
    static final int MOST_SULFUR = 72, MOST_SINTER = 80, MOST_ALTERED = 110, MOST_MUD = 14, MOST_CHIMNEYS = 3;
    public static final byte NONE = 0, WARM_BAND = 1, HOT_BAND = 2, STEAM_BAND = 3;

    /**
     * How hot a cave is, 0 to 1: nothing outside the caldera's ring and fading in over its outer part, more with depth
     * under the ground, and more again within {@link #LENS_REACH} blocks over the magma lens.
     *
     * @param ring  the caldera's ring at the column, 1 at its wall
     * @param depth blocks under the ground
     * @param gap   blocks over the magma lens's top; a large number where there is none
     * @param up    the column's upflow strength (CalderaRock.upflowAt), 0 outside the zones
     */
    static double heat(double ring, double depth, double gap, double up) {
        double in = 1.0 - ReliefGround.smooth((ring - 0.85) / 0.15);
        if (in <= 0) return 0;
        double byDepth = 0.6 * Math.min(1.0, Math.max(0.0, depth) / FULL_DEPTH);
        double byLens = gap < LENS_REACH ? 0.4 * (1.0 - Math.max(0.0, gap) / LENS_REACH) : 0.0;
        return in * Math.min(1.0, byDepth + byLens + UPFLOW_HEAT * Math.max(0.0, Math.min(1.0, up)));
    }

    static byte band(double heat) {
        return heat >= STEAMING ? STEAM_BAND : heat >= HOT ? HOT_BAND : heat >= WARM ? WARM_BAND : NONE;
    }

    static boolean on() {
        return Relief.active() && WorldgenRevision.has(WorldgenRevision.CALDERA_CAVES) && ReliefYellowstone.enabled();
    }

    /** Dresses the caves of one chunk; returns how many blocks it changed. */
    public static int generate(WorldGenLevel level, ChunkPos cp) {
        if (!on()) return 0;
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ();
        // Well outside the ring at every corner: nothing here.
        boolean any = false;
        for (int k = 0; k < 4 && !any; k++) {
            double[] l = ReliefYellowstone.local(x0 + (k & 1) * 15, z0 + (k >> 1) * 15);
            any = l != null && l[2] < 1.0;
        }
        if (!any) return 0;
        ChunkAccess chunk = level.getChunk(cp.x, cp.z);
        if (!(chunk instanceof ProtoChunk proto)) return 0;
        CarvingMask mask = proto.getCarvingMask(GenerationStep.Carving.AIR);
        if (mask == null) return 0;
        long seed = Relief.seed();
        int[] count = new int[5];
        int[] tops = new int[256], lens = new int[256];
        double[] rings = new double[256], ups = new double[256];
        java.util.Arrays.fill(tops, Integer.MIN_VALUE);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int[] changed = {0};
        // The mask holds the cells the carvers cut and the ones they were kept off: only those that are air are caves.
        mask.stream(cp).forEach(p -> {
            int lx = p.getX() - x0, lz = p.getZ() - z0;
            if (lx < 0 || lx > 15 || lz < 0 || lz > 15) return;
            if (!level.getBlockState(p).isAir()) return;
            int i = lx * 16 + lz;
            if (tops[i] == Integer.MIN_VALUE) {
                double[] l = ReliefYellowstone.local(p.getX(), p.getZ());
                rings[i] = l == null ? 9.0 : l[2];
                tops[i] = ReliefChunkGenerator.top(p.getX(), p.getZ());
                lens[i] = ReliefYellowstone.magmaTop(p.getX(), p.getZ());
                ups[i] = CalderaRock.upflowAt(p.getX(), p.getZ());
            }
            int depth = tops[i] - p.getY();
            if (depth < LEAST_DEPTH || rings[i] >= 1.0) return;
            double gap = lens[i] == Integer.MIN_VALUE ? 1e9 : p.getY() - lens[i];
            byte band = band(heat(rings[i], depth, gap, ups[i]));
            if (band == NONE) return;
            changed[0] += dress(level, m, seed, p, band, gap, count);
        });
        return changed[0];
    }

    /** One cave cell's floor, roof and walls. */
    private static int dress(WorldGenLevel level, BlockPos.MutableBlockPos m, long seed, BlockPos air, byte band, double gap,
                             int[] count) {
        int x = air.getX(), y = air.getY(), z = air.getZ(), n = 0;
        // In patches, by the place: a roll a block was speckle.
        double patch = ValueNoise.noise3D(x, y, z, 5.0, 3.0), vein = ValueNoise.noise3D(x + 911, y, z - 577, 3.0, 6.0);
        double q = SeedHash.rand01(SeedHash.hash(seed, x, z, SALT + y * 0x632BE59BD9B4E019L));
        BlockState floor = level.getBlockState(m.set(x, y - 1, z));
        if (host(floor)) {
            BlockState to = null;
            if (band == WARM_BAND) {
                if (patch > 0.25 && count[1] < MOST_SINTER) {
                    to = (vein > 0.3 ? ModBlocks.TRAVERTINE.get() : ModBlocks.SINTER.get()).defaultBlockState();
                    count[1]++;
                }
            } else if (band == HOT_BAND) {
                if (q < 0.04 && count[3] < MOST_MUD && level.getBlockState(m.set(x, y + 1, z)).isAir()) {
                    to = ModBlocks.MUD_POT.get().defaultBlockState();
                    count[3]++;
                } else if (patch > 0.15 && count[2] < MOST_ALTERED) {
                    to = ModBlocks.ALTERED_RHYOLITE.get().defaultBlockState();
                    count[2]++;
                }
            } else {
                if (q < 0.08 && count[3] < MOST_MUD && level.getBlockState(m.set(x, y + 1, z)).isAir()) {
                    to = ModBlocks.MUD_POT.get().defaultBlockState();
                    count[3]++;
                } else if (gap < CRUST_REACH && patch > 0.1) {
                    to = ModBlocks.COOLING_LAVA_CRUST.get().defaultBlockState();
                } else if (patch > 0.0 && count[2] < MOST_ALTERED) {
                    to = ModBlocks.ALTERED_RHYOLITE.get().defaultBlockState();
                    count[2]++;
                }
            }
            if (to != null) {
                n += set(level, m.set(x, y - 1, z), to);
                // A steam chimney on the hot floor, where the cave has the height for one.
                if (band != WARM_BAND && q > 0.992 && count[4] < MOST_CHIMNEYS && !to.is(ModBlocks.MUD_POT.get()) && room(level, m, x, y, z)) {
                    HotspotSigns.chimney(level, new BlockPos(x, y - 1, z), RandomSource.create(SeedHash.hash(seed, x, z, SALT ^ y)));
                    count[4]++;
                }
            }
        }
        if (band != WARM_BAND) {
            BlockState roof = level.getBlockState(m.set(x, y + 1, z));
            if (host(roof) && vein > 0.3 && count[0] < MOST_SULFUR && !com.jeladastudios.ftsgeology.worldgen.OreFilter.disabled(ModBlocks.NATIVE_SULFUR.get())) {
                n += set(level, m, ModBlocks.NATIVE_SULFUR.get().defaultBlockState());
                count[0]++;
            }
        }
        // The walls: the four cells beside this one, all inside the chunk.
        for (int k = 0; k < 4; k++) {
            int wx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), wz = z + (k == 2 ? 1 : k == 3 ? -1 : 0);
            // A wall past the chunk's edge is the next chunk's: neither read nor written from here.
            if ((wx >> 4) != (x >> 4) || (wz >> 4) != (z >> 4)) continue;
            BlockState wall = level.getBlockState(m.set(wx, y, wz));
            if (!host(wall)) continue;
            double w = ValueNoise.noise3D(wx, y, wz, 4.0, 4.0);
            BlockState to = null;
            if (band == WARM_BAND) {
                if (w > 0.5 && count[1] < MOST_SINTER) {
                    to = ModBlocks.SINTER.get().defaultBlockState();
                    count[1]++;
                }
            } else if (band == HOT_BAND) {
                // Sulfur turned off as an ore (disabledOres): the wall stays as it was.
                if (w > 0.45 && count[0] < MOST_SULFUR && !com.jeladastudios.ftsgeology.worldgen.OreFilter.disabled(ModBlocks.NATIVE_SULFUR.get())) {
                    to = ModBlocks.NATIVE_SULFUR.get().defaultBlockState();
                    count[0]++;
                } else if (w < -0.3 && count[2] < MOST_ALTERED) {
                    to = ModBlocks.ALTERED_RHYOLITE.get().defaultBlockState();
                    count[2]++;
                }
            } else if (w > -0.1 && count[2] < MOST_ALTERED) {
                to = ModBlocks.ALTERED_RHYOLITE.get().defaultBlockState();
                count[2]++;
            }
            if (to != null) n += set(level, m, to);
        }
        return n;
    }

    /** Whether a chimney has the three cells of air it may need over the floor. */
    private static boolean room(WorldGenLevel level, BlockPos.MutableBlockPos m, int x, int y, int z) {
        for (int k = 0; k < 3; k++) if (!level.getBlockState(m.set(x, y + k, z)).isAir()) return false;
        return true;
    }

    /** The land's own rock, which the heat alters: never an ore, a fluid or what holds a block entity. */
    private static boolean host(BlockState s) {
        if (s.isAir() || !s.getFluidState().isEmpty() || s.hasBlockEntity()) return false;
        // With the lens's own baked rock (CalderaRock), which the caves nearest it are cut in.
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(ModBlocks.RHYOLITE.get()) || s.is(Blocks.BLACKSTONE)
                || s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT);
    }

    private static int set(WorldGenLevel level, BlockPos p, BlockState state) {
        if (level.getBlockState(p).is(Blocks.BEDROCK)) return 0;
        level.setBlock(p, TfcCompat.translate(level, p, state), 2);
        return 1;
    }
}
