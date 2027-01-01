// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * Why two places the same distance from a fault are not shaken the same.
 *
 * <ul>
 *   <li><b>The ground.</b> Waves coming up out of rock into soft ground slow down and grow: a valley of loose soil and
 *   clay over rock rings like a bowl of jelly, as Mexico City's old lake bed did in 1985, while a town on the rock beside
 *   it is shaken far less. Soaked ground, with the water table at its top, the more.</li>
 *   <li><b>The lie of the land.</b> A hilltop or a ridge crest is shaken harder than the flat ground and the valleys
 *   round it: the waves are bent up into the hill and pile up at its top ({@link Topography}).</li>
 *   <li><b>Where the rupture ran.</b> A rupture that starts at one end and runs along its fault piles its waves up
 *   ahead of it, as a moving siren's pitch rises toward you: the ground the rupture ran toward is shaken harder than
 *   the ground it ran away from.</li>
 * </ul>
 *
 * <p>Each in units of intensity, added to what the distance alone gives.</p>
 */
public final class SiteResponse {

    private SiteResponse() {}

    /** How deep under a column its soft ground is looked for. */
    private static final int REACH = 12;
    /** How far down through a building its ground is looked for. */
    private static final int BUILT_DOWN = 32;

    /** The ground at a column against rock: up to about one unit of intensity on deep soaked soil, a little less on bare rock. */
    public static double ground(ServerLevel level, int x, int z) {
        BlockPos at = new BlockPos(x, 0, z);
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, at)) return 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int g = underBuilt(level, x, z, m);
        if (g == Integer.MIN_VALUE) return 0;
        int soft = 0;
        for (int y = g; y > g - REACH; y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (loose(s)) soft++;
            else if (!s.isAir()) break;
        }
        double a = soft >= 8 ? 0.8 : soft >= 4 ? 0.5 : soft >= 2 ? 0.2 : -0.2;
        // Soaked: the water table up near the top of the soft ground.
        if (soft >= 2) {
            var r = com.jeladastudios.ftsgeology.hydrology.SoilWater.at(level, x, z);
            if (r != null && r.depth() >= 0 && r.depth() - r.table() <= 3) a += 0.3;
        }
        return a;
    }

    /**
     * The top of the natural ground in a column, under whatever is built on it (read at a roof, a village stood on
     * rock); {@link Integer#MIN_VALUE} where no ground was found. The column's chunk must be loaded.
     */
    private static int underBuilt(ServerLevel level, int x, int z, BlockPos.MutableBlockPos m) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE) return g;
        for (int i = 0; i < BUILT_DOWN && g > level.getMinBuildHeight(); i++, g--) {
            BlockState s = level.getBlockState(m.set(x, g, z));
            if (loose(s) || ShakingDamage.ground(s) && !com.jeladastudios.ftsgeology.worldgen.TerrainProbe.isVegetation(s)
                    && !s.is(net.minecraft.tags.BlockTags.LEAVES)) break;
        }
        return g;
    }

    // === The lie of the land ================================================

    /** The columns of a cell this wide share one reading of the relief. */
    private static final int CELL = 4;
    /** How long a cell's reading is kept, ticks: a hill does not change in a quake, and a minute covers the largest. */
    private static final long KEEP = 1200;
    /** The most cells kept; past it the readings start again. */
    private static final int MOST_CELLS = 32768;
    /** How far up a lake or the sea over the ground is followed to its top. */
    private static final int WATER_UP = 64;
    private static final int[][] RING = Topography.ring();

    private static final it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap RELIEF = new it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap();
    private static net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> reliefLevel;
    private static long reliefSince = Long.MIN_VALUE;

    /**
     * The local relief at a column ({@link Topography#relief}): the natural ground there, under anything built, against
     * the mean of the ground in two rings round it, blocks; NaN where it cannot be told. A lake or the sea counts at its
     * top, so a shore is flat ground, not a hill over the lake bed. Only columns in loaded chunks are read, never a
     * chunk loaded for it. Read once for each cell of {@link #CELL} by {@link #CELL} columns, at its middle, and kept
     * {@link #KEEP} ticks when the whole ring was read: the quake asks each chunk once, but the shaking felt asks under
     * each player every tick.
     * Server thread.
     */
    public static double relief(ServerLevel level, int x, int z) {
        int cx = Math.floorDiv(x, CELL), cz = Math.floorDiv(z, CELL);
        long key = net.minecraft.world.level.ChunkPos.asLong(cx, cz);
        long now = level.getGameTime();
        synchronized (RELIEF) {
            if (reliefLevel != level.dimension() || now - reliefSince > KEEP || now < reliefSince || RELIEF.size() > MOST_CELLS) {
                RELIEF.clear();
                reliefLevel = level.dimension();
                reliefSince = now;
            }
            if (RELIEF.containsKey(key)) return RELIEF.get(key);
        }
        int mx = cx * CELL + CELL / 2, mz = cz * CELL + CELL / 2;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        double middle = surface(level, mx, mz, m);
        if (Double.isNaN(middle)) return Double.NaN;
        double[] ring = new double[RING.length];
        boolean whole = true;
        for (int i = 0; i < RING.length; i++) {
            ring[i] = surface(level, mx + RING[i][0], mz + RING[i][1], m);
            if (Double.isNaN(ring[i])) whole = false;
        }
        double r = Topography.relief(middle, ring);
        // Only a reading of the whole ring is kept: one taken at the edge of the loaded ground is read again once the
        // chunks round it are in.
        if (whole) {
            synchronized (RELIEF) {
                RELIEF.put(key, r);
            }
        }
        return r;
    }

    /** Lets go of the kept readings: a server stopping, so another world opened next does not read this one's hills. */
    public static void clear() {
        synchronized (RELIEF) {
            RELIEF.clear();
            reliefLevel = null;
            reliefSince = Long.MIN_VALUE;
        }
    }

    /** The ground a column stands at for its relief: under anything built, at the top of water over it; NaN unread. */
    private static double surface(ServerLevel level, int x, int z, BlockPos.MutableBlockPos m) {
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) return Double.NaN;
        int g = underBuilt(level, x, z, m);
        if (g == Integer.MIN_VALUE) return Double.NaN;
        int top = g;
        for (int i = 0; i < WATER_UP && !level.getBlockState(m.set(x, top + 1, z)).getFluidState().isEmpty(); i++) top++;
        return top;
    }

    /**
     * How much the lie of the land adds to the shaking at a column, in units of intensity (the Mercalli increase of
     * {@link Topography#mercalliIncrease} brought to the mod's scale); 0 with {@code topographicAmplification} off.
     */
    public static double topography(ServerLevel level, int x, int z) {
        if (!com.jeladastudios.ftsgeology.config.GeyserConfig.TOPOGRAPHIC_AMPLIFICATION.get()) return 0.0;
        return topographyMercalli(relief(level, x, z)) / ShakingMeasures.MMI_PER_INTENSITY;
    }

    /** The Mercalli increase a relief gives with the config as it is: 0 with {@code topographicAmplification} off. */
    public static double topographyMercalli(double relief) {
        if (!com.jeladastudios.ftsgeology.config.GeyserConfig.TOPOGRAPHIC_AMPLIFICATION.get()) return 0.0;
        return Topography.mercalliIncrease(relief, com.jeladastudios.ftsgeology.config.GeyserConfig.TOPOGRAPHIC_AMPLIFICATION_MAX.get());
    }

    // === The rupture's way ==================================================

    /**
     * How much more the shaking is where the rupture ran toward: nothing at the place it started, up to four tenths of a
     * unit at the far end of the stretch it ran along.
     */
    public static double directivity(BlockPos epicentre, QuakePlanner.TracePoint at, List<QuakePlanner.TracePoint> trace) {
        if (at == null || trace.size() < 2) return 0;
        double run = Math.hypot(at.x() - epicentre.getX(), at.z() - epicentre.getZ());
        double reach = 0;
        for (QuakePlanner.TracePoint t : trace) reach = Math.max(reach, Math.hypot(t.x() - epicentre.getX(), t.z() - epicentre.getZ()));
        return reach < 1 ? 0 : 0.4 * Math.min(1.0, run / reach);
    }

    private static boolean loose(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(net.minecraftforge.common.Tags.Blocks.GRAVEL)
                || s.is(Blocks.CLAY) || s.is(Blocks.MUD) || s.is(Blocks.SNOW_BLOCK)
                || s.is(com.jeladastudios.ftsgeology.hydrology.SoilBlocks.NATURAL_GROUND);
    }
}
