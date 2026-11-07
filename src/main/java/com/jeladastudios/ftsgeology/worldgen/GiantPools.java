package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.util.ColumnCache;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.concurrent.atomic.LongAdder;

/**
 * The giant hot pools of the geothermal basins (worlds since {@code WorldgenRevision.GIANT_POOLS}): at most one to a
 * basin, a Grand Prismatic, built as every spring is ({@link SpringForm}) at a stage of its own,
 * {@link HotSpringShape#GIANT_STAGE}: some thirty blocks across, a funnel eight deep, an apron twelve out, its colours
 * half as wide again as a stage four pool's.
 *
 * <p>Where: one place to a {@link #CELL}-block cell, the first of a cell's hashed places that stands in a basin's
 * ground (beside a rift's crack in one of its fields, its pool clear of the crack, or deep in a plume's or an arc's
 * basin); and none within {@link #SPACING} blocks of a neighbouring cell's place that wins by its hash. That is read off
 * the map alone, so every chunk agrees on it in any order, and the springs, geysers and terraces round it keep off its
 * ground whether it is built or not. It is built with the surface features of its middle's chunk, from that chunk's
 * neighbours' finished ground like any spring, and turned down there as a spring is (open water, a river, broken ground,
 * an explosion crater).</p>
 *
 * <p>The pool is a spring like the others, its line's stage cap set to the giant stage: a quake re-sites it, a fouled pool
 * is flushed and a blocked one dug out at that stage, by the same water rule. It is built full at generation and never
 * grows further; a spring a quake starts is never giant.</p>
 */
public final class GiantPools {

    private GiantPools() {}

    /** One giant to a square this many blocks across, at most. */
    static final int CELL = 1024;

    /** How many places of a cell are tried, in hash order. */
    static final int TRIES = 256;

    /** The share of the cells whose place is in a wide basin (a plume's, an arc's) that keep it: such a basin runs on for kilometres. */
    static final double WIDE_SHARE = 0.3;

    /** How near two giants may stand, blocks: further than a field beside a crack is long. */
    static final int SPACING = 700;

    /** How far a giant's pool, apron and colours reach from its middle, blocks. */
    public static final int REACH = 56;

    /** Its middle's least distance from a rift crack's edge, and the most: its pool clear of the crack, its band hot. */
    static final double CRACK_NEAR = 26.0, CRACK_FAR = 36.0;
    /**
     * How much further out the band's near and far edges lie from Yellowstone's revision, where a giant's pool is wider
     * ({@link HotSpringShape#radiusFor}): the near edge clear of the wider pool, the far one still in the crack's heat.
     */
    static final double WIDER_NEAR = 6.0, WIDER_FAR = 3.0;

    /** {@link #CRACK_NEAR} for this world's pools. */
    static double crackNear() {
        return CRACK_NEAR + (WorldgenRevision.has(WorldgenRevision.YELLOWSTONE) ? WIDER_NEAR : 0);
    }

    /** {@link #CRACK_FAR} for this world's pools. */
    static double crackFar() {
        return CRACK_FAR + (WorldgenRevision.has(WorldgenRevision.YELLOWSTONE) ? WIDER_FAR : 0);
    }

    private static final long SALT = 0x7A11C0FFEE5EED42L;

    static boolean on() {
        return WorldgenRevision.has(WorldgenRevision.GIANT_POOLS) && GeyserConfig.HOTSPOTS_ENABLED.get()
                && !com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active() && HotSpringShape.springForm();
    }

    /**
     * {@link #on()} in this level: the overworld only. The cache is the seed's, and every dimension has the seed; a cell
     * asked from the Nether's surface pass was answered from the Nether's plates and kept for the overworld.
     */
    static boolean on(ServerLevel level) {
        return on() && net.minecraft.world.level.Level.OVERWORLD.equals(level.dimension());
    }

    private record Held(long seed, int[] site) {}

    private static final ColumnCache<Held> CACHE = new ColumnCache<>(10);

    public static void clear() {
        CACHE.clear();
    }

    private static final LongAdder TRIED = new LongAdder(), BUILT = new LongAdder(), REFUSED = new LongAdder();

    public static String summary() {
        return "giant pools: " + TRIED.sum() + " tried, " + BUILT.sum() + " built, " + REFUSED.sum() + " refused";
    }

    static void counted(boolean built) {
        TRIED.increment();
        (built ? BUILT : REFUSED).increment();
    }

    /** A cell's place before its neighbours are asked: {x, z} or null where no place of it is a basin's. */
    static int[] candidate(ServerLevel level, int cx, int cz) {
        long key = ColumnCache.key(cx, cz);
        long seed = level.getSeed();
        Held h = CACHE.get(key);
        if (h != null && h.seed == seed) return h.site;
        boolean server = level.getServer() != null && level.getServer().isSameThread();
        if (server) com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.enterExact();
        int[] site = null;
        try {
            for (int i = 0; i < TRIES && site == null; i++) {
                long r = SeedHash.mix(SeedHash.hash(seed, cx, cz, SALT) + i * 0x9E3779B97F4A7C15L);
                int x = cx * CELL + 64 + (int) Long.remainderUnsigned(r, CELL - 128);
                int z = cz * CELL + 64 + (int) Long.remainderUnsigned(r >>> 24, CELL - 128);
                if (fits(level, x, z)) site = new int[] {x, z};
            }
            // In a wide basin a second die, as for the craters: a giant to a few square kilometres, not one to every cell.
            if (site != null && !GeothermalBasin.crackField(site[0], site[1])
                    && SeedHash.rand01(SeedHash.hash(seed, cx, cz, SALT ^ 2)) >= WIDE_SHARE) {
                site = null;
            }
        } finally {
            if (server) com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.exitExact();
        }
        // Kept whether or not there are rivers: the network opens as the world's generator is wired, before any chunk is
        // made, and where it never opens (rivers off, another generator) asking again cost every chunk 256 tries a cell.
        CACHE.put(key, new Held(seed, site));
        return site;
    }

    /** Whether a place is a basin's ground a giant may stand on, from the map alone. */
    static boolean fits(ServerLevel level, int x, int z) {
        boolean basin;
        if (GeothermalBasin.crackField(x, z)) {
            double off = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.stripDistance(x, z, 64.0);
            basin = off >= crackNear() && off <= crackFar();
        } else if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.stripDistance(x, z, crackNear()) >= 0) {
            basin = false;
        } else {
            basin = GeothermalBasin.craterGround(level, x, z, true);
        }
        return basin && !riverNear(x, z);
    }

    /** How far from its middle a giant keeps a river's channel or a lake, blocks: its pool and a few blocks more. */
    static final int RIVER_CLEAR = 30;

    /**
     * Whether a river or a lake of the network comes within {@link #RIVER_CLEAR} of a place: the build turns a giant down
     * over water, and a place turned down still keeps the springs off its ground, so the place is not chosen there.
     */
    private static boolean riverNear(int x, int z) {
        if (!com.jeladastudios.ftsgeology.hydrology.RiverNetwork.ready()) return false;
        for (int dx = -RIVER_CLEAR; dx <= RIVER_CLEAR; dx += 5) {
            for (int dz = -RIVER_CLEAR; dz <= RIVER_CLEAR; dz += 5) {
                if (dx * dx + dz * dz > RIVER_CLEAR * RIVER_CLEAR) continue;
                if (com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(x + dx, z + dz).within(3.0)) return true;
            }
        }
        return false;
    }

    /** A cell's giant: its place, unless a neighbouring cell's stands within {@link #SPACING} and wins by its hash. */
    static int[] site(ServerLevel level, int cx, int cz) {
        if (!on(level)) return null;
        int[] c = candidate(level, cx, cz);
        if (c == null) return null;
        long own = SeedHash.hash(level.getSeed(), cx, cz, SALT ^ 1);
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                if (i == 0 && j == 0) continue;
                int[] o = candidate(level, cx + i, cz + j);
                if (o == null || Math.hypot(o[0] - c[0], o[1] - c[1]) >= SPACING) continue;
                if (Long.compareUnsigned(SeedHash.hash(level.getSeed(), cx + i, cz + j, SALT ^ 1), own) < 0) return null;
            }
        }
        return c;
    }

    /** Whether a giant's place, built or not, lies within {@code margin} blocks past its reach. */
    public static boolean near(ServerLevel level, int x, int z, int margin) {
        if (!on(level)) return false;
        int r = REACH + margin;
        for (int cx = Math.floorDiv(x - r, CELL); cx <= Math.floorDiv(x + r, CELL); cx++) {
            for (int cz = Math.floorDiv(z - r, CELL); cz <= Math.floorDiv(z + r, CELL); cz++) {
                int[] s = site(level, cx, cz);
                if (s != null && Math.hypot(s[0] - x, s[1] - z) <= r) return true;
            }
        }
        return false;
    }

    /** Builds the giant whose middle is in this chunk, if one is: from the surface pass, its neighbours loaded. */
    static void tryChunk(ServerLevel level, ChunkPos cp) {
        if (!on(level)) return;
        int[] s = site(level, Math.floorDiv(cp.getMiddleBlockX(), CELL), Math.floorDiv(cp.getMiddleBlockZ(), CELL));
        if (s == null || s[0] >> 4 != cp.x || s[1] >> 4 != cp.z) return;
        counted(HotSpringSites.placeGiantAt(level, s[0], s[1], true));
    }

    /** {@code /geology debug giants <half>}: the giants' places round here. */
    public static String census(ServerLevel level, int x0, int z0, int half) {
        // Not asked in another dimension: its answers would sit in the overworld's cache.
        if (!on(level)) return "giant pools: none in this world or dimension";
        StringBuilder sb = new StringBuilder();
        int n = 0, cand = 0;
        for (int cx = Math.floorDiv(x0 - half, CELL); cx <= Math.floorDiv(x0 + half, CELL); cx++) {
            for (int cz = Math.floorDiv(z0 - half, CELL); cz <= Math.floorDiv(z0 + half, CELL); cz++) {
                if (candidate(level, cx, cz) != null) cand++;
                int[] s = site(level, cx, cz);
                if (s == null) continue;
                n++;
                if (sb.length() < 1200) sb.append(" [").append(s[0]).append(',').append(s[1]).append(']');
            }
        }
        return String.format(java.util.Locale.ROOT, "giant pools round %d,%d (half %d): %d cells with a basin's place, %d sites;%s",
                x0, z0, half, cand, n, sb);
    }
}
