// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.block.SinterCrustBlock;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.ExplosionCraters;
import com.jeladastudios.ftsgeology.worldgen.GiantPools;
import com.jeladastudios.ftsgeology.worldgen.HotspotSigns;
import com.jeladastudios.ftsgeology.worldgen.OreFilter;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hot ground on Yellowstone's caldera floor (HOT_CRUST): pockets of scalding water or boiling mud under a thin crust of
 * sinter, as at Norris, where the ground is a shell over water at the boil and people have gone through it. A pocket
 * shows only as a patch of bleached ground with a steaming chimney at its edge; the crust over it breaks under whoever
 * walks on it without care (SinterCrustBlock).
 *
 * <p>The floor is set out in cells of {@link #CELL} blocks; a cell may hold one pocket, a disc two to four blocks
 * across its radius: its inner columns the pocket under thin crust, a rim of solid sinter round them, a halo of bleached
 * ground past that. Whether a column is inner, rim or halo is a matter of its distance from the pocket's middle alone,
 * and the distance changes by a block at most from a column to the next, so every inner column's neighbours are inner or
 * rim: the pocket is a closed box built of its own columns, whichever chunks they fall in, and nothing next to it is
 * read. Never under the geyser basins, by the lake, on the ground kept round Old Faithful and Grand Prismatic, by a
 * river, a crater or a great pool, or out near the caldera's wall, where the floor does not sink in one piece when the
 * caldera collapses.</p>
 */
public final class HotCrust {

    private HotCrust() {}

    /** The side of a cell, blocks; a pocket's middle keeps four blocks inside its cell, so two never touch. */
    static final int CELL = 24;
    private static final long SALT_CELL = 0x485C4E57L, SALT_HOT = 0x1D0C4A57L;
    /** The share of cells that may hold a pocket, and how hot the ground has to be for one (a field a few hundred blocks across). */
    static final double DICE = 0.45, HOT_EDGE = 0.35;
    static final double HOT_SCALE = 220;
    /** Out to this far toward the wall, off ground this hot for the basins, and this far from the lake's shore (1 at the shore). */
    static final double RING_MOST = 0.80, THERMAL_MOST = 0.05, LAKE_LEAST = 1.5;
    /** How far past its rim a pocket bleaches the ground. */
    static final int HALO = 3;
    /** What a column is to a pocket. */
    public static final byte OUT = 0, HALO_PART = 1, RIM = 2, INNER = 3;

    /** A cell's pocket: its middle, its radius (2 to 4), whether it holds mud rather than water, and its cell's dice. */
    record Pocket(int x, int z, int r, boolean mud, long hash) {}

    /** The pocket a cell may hold, from the seed alone; null for a cell with none. */
    static Pocket cell(long seed, int i, int j) {
        long h = SeedHash.hash(seed, i, j, SALT_CELL);
        if (SeedHash.rand01(h) >= DICE) return null;
        int x = i * CELL + 4 + (int) (h >>> 8 & 15), z = j * CELL + 4 + (int) (h >>> 20 & 15);
        return new Pocket(x, z, 2 + (int) Math.floorMod(h >>> 32, 3), (h >>> 40 & 7) >= 5, h);
    }

    /** What a column {@code d} blocks from the middle of a pocket of radius {@code r} is to it. */
    static byte part(double d, int r) {
        return d <= r - 1 ? INNER : d <= r ? RIM : d <= r + HALO ? HALO_PART : OUT;
    }

    /** How hot the floor is here for these pockets: over {@link #HOT_EDGE} in the fields that hold them. */
    static double hot(long seed, int x, int z) {
        return Simplex.fbm(seed ^ SALT_HOT, x, z, HOT_SCALE, 2, 0.5);
    }

    /** Whether a pocket may stand where the ring, the basins' heat, the lake and the field's own heat are these. */
    static boolean allowed(double ring, double thermal, double lake, double hot) {
        return ring < RING_MOST && thermal < THERMAL_MOST && lake >= LAKE_LEAST && hot > HOT_EDGE;
    }

    /**
     * The chance a tick that a thin crust gives way under what stands on it: none under one who treads with care,
     * more under a heavier body and a running one, and more as the caldera wakes ({@code unrest} 0 to 1).
     *
     * @param weight the body's width times its height, a player's about 1
     */
    public static double breakChance(double base, double weight, boolean sprint, boolean careful, double unrest) {
        if (careful) return 0;
        double w = Math.max(0.3, Math.min(3.0, weight));
        return Math.min(0.5, base * w * (sprint ? 2.5 : 1.0) * (1.0 + 2.0 * Math.max(0.0, Math.min(1.0, unrest))));
    }

    /** Whether this world has them. */
    static boolean on() {
        return Relief.active() && WorldgenRevision.has(WorldgenRevision.HOT_CRUST) && ReliefYellowstone.enabled();
    }

    /** The level of a cell's pocket once looked at (the block its water or mud stands in), MIN_VALUE for none; by cell. */
    private static final ConcurrentHashMap<Long, Integer> LEVELS = new ConcurrentHashMap<>();

    /** Forgets what was worked out, as a server opens or closes. */
    public static void clear() {
        LEVELS.clear();
    }

    /**
     * The level a cell's pocket stands at, or MIN_VALUE where the cell has none or its ground will not take one. Worked
     * out and then kept (never inside the map's own call: the rivers it asks about may be waited for).
     */
    private static int level(ServerLevel level, long seed, int i, int j) {
        long key = (long) i << 32 | (j & 0xFFFFFFFFL);
        Integer kept = LEVELS.get(key);
        if (kept != null) return kept;
        int found = look(level, seed, i, j);
        LEVELS.put(key, found);
        return found;
    }

    private static int look(ServerLevel level, long seed, int i, int j) {
        // The exact ground, on the server's thread too: read off its blunt light tiles there (a spring's placing asks
        // near land not built yet), a level worked out from them was kept for the chunks' workers to lay the pocket by.
        boolean server = level.getServer() != null && level.getServer().isSameThread();
        if (server) ServerThreadGround.enterExact();
        try {
            return lookExact(level, seed, i, j);
        } finally {
            if (server) ServerThreadGround.exitExact();
        }
    }

    private static int lookExact(ServerLevel level, long seed, int i, int j) {
        Pocket p = cell(seed, i, j);
        if (p == null) return Integer.MIN_VALUE;
        double[] l = ReliefYellowstone.local(p.x, p.z);
        if (l == null || l[2] >= RING_MOST) return Integer.MIN_VALUE;
        if (!allowed(l[2], ReliefYellowstone.thermal(p.x, p.z), ReliefYellowstone.lake(l[0], l[1]), hot(seed, p.x, p.z))) {
            return Integer.MIN_VALUE;
        }
        if (ReliefYellowstone.reserved(p.x, p.z, p.r + 20)) return Integer.MIN_VALUE;
        int reach = p.r + HALO;
        for (int k = 0; k < 5; k++) {
            int x = p.x + (k == 1 ? reach : k == 2 ? -reach : 0), z = p.z + (k == 3 ? reach : k == 4 ? -reach : 0);
            if (RiverNetwork.at(x, z).within(8)) return Integer.MIN_VALUE;
        }
        if (ExplosionCraters.near(level, p.x, p.z, p.r + 6) || GiantPools.near(level, p.x, p.z, p.r + 6)) return Integer.MIN_VALUE;
        // Level ground: the middle and eight points most of the way out within a block of each other, clear of the sea.
        int low = ReliefChunkGenerator.top(p.x, p.z), high = low;
        double out = 0.7 * p.r;
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4;
            int t = ReliefChunkGenerator.top(p.x + (int) Math.round(Math.cos(a) * out), p.z + (int) Math.round(Math.sin(a) * out));
            low = Math.min(low, t);
            high = Math.max(high, t);
        }
        if (high - low > 1 || low <= level.getSeaLevel() + 3) return Integer.MIN_VALUE;
        return low - 1;
    }

    /**
     * Where a pocket's chimney stands: a column of its rim, at a bearing by its cell's dice (the first rim column in
     * from the rim's outside along that bearing).
     */
    static int[] vent(Pocket p) {
        double bearing = (p.hash >>> 44 & 0xFF) / 256.0 * Math.PI * 2;
        for (double t = p.r; t > p.r - 1.5; t -= 0.1) {
            int dx = (int) Math.round(Math.cos(bearing) * t), dz = (int) Math.round(Math.sin(bearing) * t);
            if (part(Math.hypot(dx, dz), p.r) == RIM) return new int[]{p.x + dx, p.z + dz};
        }
        return new int[]{p.x + p.r, p.z};
    }

    /** A pocket with the level it stands at. */
    private record Laid(Pocket p, int level) {}

    private static List<Laid> around(ServerLevel level, long seed, int x0, int z0, int x1, int z1, int margin) {
        List<Laid> out = null;
        int most = 4 + HALO + margin;
        for (int i = Math.floorDiv(x0 - most, CELL); i <= Math.floorDiv(x1 + most, CELL); i++) {
            for (int j = Math.floorDiv(z0 - most, CELL); j <= Math.floorDiv(z1 + most, CELL); j++) {
                int w = level(level, seed, i, j);
                if (w == Integer.MIN_VALUE) continue;
                if (out == null) out = new ArrayList<>();
                out.add(new Laid(cell(seed, i, j), w));
            }
        }
        return out == null ? List.of() : out;
    }

    /** Whether a pocket, its rim or its halo lies within {@code margin} blocks of a column: no spring or geyser is built there. */
    public static boolean near(ServerLevel level, int x, int z, int margin) {
        if (!on()) return false;
        double[] l = ReliefYellowstone.local(x, z);
        if (l == null || l[2] > RING_MOST + 0.1) return false;
        for (Laid p : around(level, Relief.seed(), x, z, x, z, margin)) {
            if (Math.hypot(x - p.p.x, z - p.p.z) <= p.p.r + HALO + margin) return true;
        }
        return false;
    }

    /** The nearest pocket to a column within {@code cells} cells, {x, z, level}; null where there is none. For a test. */
    public static int[] nearest(ServerLevel level, int x, int z, int cells) {
        if (!on()) return null;
        long seed = Relief.seed();
        int ci = Math.floorDiv(x, CELL), cj = Math.floorDiv(z, CELL);
        int[] best = null;
        double bestD = Double.MAX_VALUE;
        for (int ring = 0; ring <= cells; ring++) {
            // A ring further out can hold nothing nearer than the best of the rings inside it by more than a cell.
            if (best != null && (ring - 1) * CELL > bestD) break;
            for (int i = ci - ring; i <= ci + ring; i++) {
                for (int j = cj - ring; j <= cj + ring; j++) {
                    if (Math.max(Math.abs(i - ci), Math.abs(j - cj)) != ring) continue;
                    int w = level(level, seed, i, j);
                    if (w == Integer.MIN_VALUE) continue;
                    Pocket p = cell(seed, i, j);
                    double d = Math.hypot(p.x - x, p.z - z);
                    if (d < bestD) {
                        bestD = d;
                        best = new int[]{p.x, p.z, w};
                    }
                }
            }
        }
        return best;
    }

    /** Lays this chunk's share of every pocket that reaches into it. Reads and writes the chunk's own columns only. */
    public static void generate(WorldGenLevel level, ChunkPos cp) {
        if (!on()) return;
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ();
        double[] mid = ReliefYellowstone.local(x0 + 8, z0 + 8);
        if (mid == null || mid[2] > RING_MOST + 0.1) return;
        long seed = Relief.seed();
        List<Laid> pockets = around(level.getLevel(), seed, x0, z0, x0 + 15, z0 + 15, 0);
        if (pockets.isEmpty()) return;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = x0 + dx, z = z0 + dz;
                Laid in = null;
                byte what = OUT;
                for (Laid p : pockets) {
                    byte part = part(Math.hypot(x - p.p.x, z - p.p.z), p.p.r);
                    if (part > what) {
                        what = part;
                        in = p;
                    }
                }
                if (in == null) continue;
                column(level, m, in, what, x, z);
            }
        }
    }

    private static void column(WorldGenLevel level, BlockPos.MutableBlockPos m, Laid in, byte what, int x, int z) {
        int w = in.level, g = StepClear.bareY(level, x, z);
        if (g == Integer.MIN_VALUE) return;
        Pocket p = in.p;
        int[] vent = vent(p);
        int vx = vent[0], vz = vent[1];
        if (what == HALO_PART) {
            halo(level, m, x, g, z, Math.hypot(x - vx, z - vz) <= 1.6);
            return;
        }
        StepClear.off(level, x, g, z);
        // Inner only where the ground is the crust's own level: a column that is not is rim, which is solid, and the
        // box stays closed. By the ground alone, never by what stands on it: a tree's trunk there may be the next
        // chunk's, laid before this one or after.
        boolean inner = what == INNER && g == w + 1;
        if (inner) {
            StepClear.cover(level, x, g, z, 2);
            set(level, m.set(x, w - 1, z), p.mud ? Blocks.MUD.defaultBlockState() : ModBlocks.MUD_POT.get().defaultBlockState());
            set(level, m.set(x, w, z), p.mud ? ModBlocks.MUD_POT.get().defaultBlockState() : Blocks.WATER.defaultBlockState());
            set(level, m.set(x, w + 1, z), ModBlocks.SINTER_CRUST.get().defaultBlockState().setValue(SinterCrustBlock.THIN, true));
            return;
        }
        // The rim, and any inner column the ground does not suit: solid sinter the pocket's depth through, so nothing
        // of it stands open at its side, with the crust on top where the ground is level with it.
        for (int y = w - 1; y <= w; y++) set(level, m.set(x, y, z), ModBlocks.SINTER.get().defaultBlockState());
        if (g <= w + 1) {
            StepClear.cover(level, x, Math.max(g, w), z, 2);
            if (g == w + 1) set(level, m.set(x, w + 1, z), ModBlocks.SINTER_CRUST.get().defaultBlockState());
            if (x == vx && z == vz) {
                HotspotSigns.chimney(level, new BlockPos(x, Math.max(g, w), z), RandomSource.create(p.hash));
            }
        }
    }

    /** The bleached ground round a pocket: the top block only, and only the land's own soil or rock. */
    private static void halo(WorldGenLevel level, BlockPos.MutableBlockPos m, int x, int g, int z, boolean byVent) {
        BlockState top = level.getBlockState(m.set(x, g, z));
        if (!natural(top) || !level.getBlockState(m.set(x, g + 1, z)).getFluidState().isEmpty()) return;
        double n = ValueNoise.noise(x, z, 2.5);
        // Native sulfur by a vent unless the pack has turned it off (disabledOres): then the ground is bleached as
        // further out.
        BlockState to = byVent && n > -0.2 && !OreFilter.disabled(ModBlocks.NATIVE_SULFUR.get())
                ? ModBlocks.NATIVE_SULFUR.get().defaultBlockState()
                : n > 0.35 ? Blocks.CALCITE.defaultBlockState()
                : n > 0.0 ? Blocks.WHITE_TERRACOTTA.defaultBlockState()
                : n > -0.35 ? Blocks.CLAY.defaultBlockState() : null;
        if (to == null) return;
        StepClear.cover(level, x, g, z, 2);
        set(level, m.set(x, g, z), to);
    }

    private static boolean natural(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(Blocks.GRAVEL) || s.is(Blocks.SAND)
                || s.is(ModBlocks.RHYOLITE.get()) || s.is(ModBlocks.ALTERED_RHYOLITE.get());
    }

    private static void set(WorldGenLevel level, BlockPos p, BlockState state) {
        BlockState s = level.getBlockState(p);
        if (s.is(Blocks.BEDROCK) || s.hasBlockEntity()) return;
        level.setBlock(p, TfcCompat.translate(level, p, state), 2);
    }
}
