// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Snow and ice melting round something warm: a hot spring's bed ({@link #box}), a hot radiator ({@link #sample}) and a
 * geyser's vent ({@link #surface}).
 * Snow layers, snow blocks and powder snow go to air, ice and frosted ice to water, and TerraFirmaCraft's own snow and
 * ice the same way; packed and blue ice are left alone, as glaciers are.
 */
public final class Thaw {

    private Thaw() {}

    /**
     * The hot spring's thaw, as it always was: every block of the box round {@code center}, {@code r} across and from
     * {@code dyMin} to {@code dyMax} in height; nothing where the box (and the blocks round it a melt updates) runs into
     * ground still loading.
     *
     * @return the columns snow was melted in ({@code x << 32 ^ z}), so its edge can be softened; null where there were none
     */
    public static it.unimi.dsi.fastutil.longs.LongOpenHashSet box(ServerLevel level, BlockPos center, int r, int dyMin, int dyMax) {
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                if (!Loaded.at(level, center.getX() + sx * (r + 1), center.getZ() + sz * (r + 1))) return null;
            }
        }
        it.unimi.dsi.fastutil.longs.LongOpenHashSet melted = null;
        for (BlockPos p : BlockPos.betweenClosed(center.offset(-r, dyMin, -r), center.offset(r, dyMax, r))) {
            BlockState s = level.getBlockState(p);
            if (meltsToAir(s)) {
                level.setBlock(p.immutable(), Blocks.AIR.defaultBlockState(), 3);
                if (melted == null) melted = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
                melted.add(((long) p.getX() << 32) ^ (p.getZ() & 0xFFFFFFFFL));
            } else if (meltsToWater(s)) {
                level.setBlock(p.immutable(), Blocks.WATER.defaultBlockState(), 3);
            }
        }
        return melted;
    }

    /**
     * A radiator's thaw: {@code n} cells picked at random from the same box, so a hot radiator looks over most of its
     * box in a couple of minutes for a dozen reads every five seconds. Gentler than the spring's: snow blocks and ice a
     * player placed are left alone (an igloo, an ice floor), and ice melts only where it lies on water, as a frozen
     * pond's top does. A layer of snow or powder snow melts whoever put it there: nobody builds with them, and a player
     * trying the radiator out lays a few to watch them go (round 278). The caller checks the ground is loaded
     * ({@link Loaded#near} with one block over {@code r}). Returns the cells read.
     */
    public static int sample(ServerLevel level, BlockPos center, int r, int dyMin, int dyMax, int n, RandomSource rng) {
        if (r < 0 || n <= 0 || dyMax < dyMin) return 0;
        int span = 2 * r + 1, tall = dyMax - dyMin + 1;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int reads = 0;
        for (int i = 0; i < n; i++) {
            int x = center.getX() - r + rng.nextInt(span), z = center.getZ() - r + rng.nextInt(span);
            int y = center.getY() + dyMin + rng.nextInt(tall);
            reads += melt(level, at.set(x, y, z));
        }
        return reads;
    }

    /**
     * A geyser's thaw (round 278): {@code n} columns picked at random within {@code r} across of {@code (cx, cz)}, and
     * the top block of each melted by {@link #sample}'s rules, so the snow that lay on a geyser's mound and round its
     * vent goes wherever the mound is high, as Yellowstone's geyser basins lie bare through the winter. The top is the
     * column's surface height, which counts a layer of snow. The caller checks the ground is loaded ({@link
     * Loaded#near} with one block over {@code r}). Returns the cells read.
     */
    public static int surface(ServerLevel level, int cx, int cz, int r, int n, RandomSource rng) {
        if (r < 0 || n <= 0) return 0;
        int span = 2 * r + 1;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int reads = 0;
        for (int i = 0; i < n; i++) {
            int x = cx - r + rng.nextInt(span), z = cz - r + rng.nextInt(span);
            int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z) - 1;
            reads += melt(level, at.set(x, y, z));
        }
        return reads;
    }

    /** One cell of {@link #sample} or {@link #surface}: melted if it is snow or ice to melt. Returns the cells read. */
    private static int melt(ServerLevel level, BlockPos.MutableBlockPos at) {
        BlockState s = level.getBlockState(at);
        boolean air = meltsToAir(s), water = !air && meltsToWater(s);
        if (!air && !water) return 1;
        // One lookup, not a copy of the chunk's record: a radiator beside an igloo's walls hits them every survey.
        if (!meltsPlaced(s) && PlayerBuilt.contains(level, at)) return 1;
        if (air) {
            level.setBlock(at.immutable(), Blocks.AIR.defaultBlockState(), 3);
            return 1;
        }
        if (!level.getFluidState(at.below()).is(FluidTags.WATER)) return 2;
        level.setBlock(at.immutable(), Blocks.WATER.defaultBlockState(), 3);
        return 2;
    }

    /** Snow that melts away to nothing. */
    public static boolean meltsToAir(BlockState s) {
        return s.is(Blocks.SNOW) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW) || TfcCompat.meltsToAir(s);
    }

    /** Snow a radiator melts even where a player put it: the thin layer and powder snow, not a snow block. */
    public static boolean meltsPlaced(BlockState s) {
        return s.is(Blocks.SNOW) || s.is(Blocks.POWDER_SNOW);
    }

    /** Ice that melts to water. */
    public static boolean meltsToWater(BlockState s) {
        return s.is(Blocks.ICE) || s.is(Blocks.FROSTED_ICE) || TfcCompat.meltsToWater(s);
    }
}
