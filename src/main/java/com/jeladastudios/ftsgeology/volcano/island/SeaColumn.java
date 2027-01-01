// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.block.BasaltLayerBlock;
import com.jeladastudios.ftsgeology.block.VolcanicAshBlock;
import com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The only hand that sets an island's blocks (round 409). It keeps one promise about every column it touches: from the
 * column's top block up to the sea's face every block is still water, and over the face none is. A column is only ever
 * raised from its own top, block on block, each taking the water's place as it is set, and lowered from its top, each
 * block giving its place back to the water; nothing is dug and nothing is set with nothing under it. So the sea has no
 * holes and nothing hangs in the air, whatever the island does and wherever the server stops.
 *
 * <p>Nothing a player placed is written over, no block with something in it (a chest in a wreck) and nothing it does
 * not know as sea: the column then stands still.</p>
 */
final class SeaColumn {

    private SeaColumn() {}

    /** What a column cannot be: read or raised. */
    static final int NONE = Integer.MIN_VALUE;

    /** Heights are kept in eighths of a block, so that a sheet of basalt on top counts. */
    static final int WHOLE = 8;

    /** Which rock a block of the island is: by where it lies, so that a column raised twice comes out the same. */
    interface Rocks {
        /** The block at a height {@code h} over the sea; {@code skin}: the column's top one. */
        BlockState at(int x, int h, int z, boolean skin);
    }

    /**
     * How high a column stands, in eighths of a block over the sea (0: ground level with the water's face), without its
     * plants and its ice; {@link #NONE} where its top is no ground the island may stand on. Ash counts: like snow it stops
     * nobody's way, so the chunk's own map of the ground looks through it, and a sheet laid as a column's top was found
     * missing at the next look and laid again for good (round 416).
     */
    static int height(ServerLevel level, LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int z, int sea) {
        int y = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x & 15, z & 15);
        for (int i = 0; i < 8 && chunk.getBlockState(m.set(x, y + 1, z)).is(ModBlocks.VOLCANIC_ASH.get()); i++) y++;
        for (int i = 0; i < 24 && y > level.getMinBuildHeight(); i++, y--) {
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (s.is(ModBlocks.BASALT_LAYER.get())) {
                int l = s.getValue(BasaltLayerBlock.LAYERS);
                return (y - sea) * WHOLE + l;
            }
            if (s.is(ModBlocks.VOLCANIC_ASH.get())) return (y - sea) * WHOLE + s.getValue(VolcanicAshBlock.LAYERS);
            if (replaceable(s) || !s.blocksMotion()) continue;
            return (y - sea + 1) * WHOLE;
        }
        return NONE;
    }

    /** What an island's rock may take the place of: water, air, what grows in the sea, ice and thin sheets on the ground. */
    static boolean replaceable(BlockState s) {
        if (s.isAir() || s.is(Blocks.WATER) || s.is(Blocks.BUBBLE_COLUMN)) return true;
        if (s.hasBlockEntity()) return false;
        if (s.is(Blocks.SEAGRASS) || s.is(Blocks.TALL_SEAGRASS) || s.is(Blocks.KELP) || s.is(Blocks.KELP_PLANT)
                || s.is(Blocks.SEA_PICKLE) || s.is(Blocks.SNOW) || s.is(Blocks.ICE) || s.is(Blocks.FROSTED_ICE)) return true;
        return s.is(net.minecraft.tags.BlockTags.CORALS) || s.is(net.minecraft.tags.BlockTags.WALL_CORALS)
                || s.is(net.minecraft.tags.BlockTags.SMALL_FLOWERS) || s.is(ModBlocks.VOLCANIC_ASH.get()) || s.canBeReplaced() && s.getFluidState().isEmpty();
    }

    /** The flags its blocks are set with: seen by clients, no neighbour told, and Flowing Fluids left no water to move. */
    private static int flags() {
        return FlowingFluidsRivers.takeUpFlags();
    }

    private static void put(ServerLevel level, BlockPos p, BlockState s, boolean finite, int flags) {
        // A finite sea would push the water it stands in up over it: the water goes first, the rock at once after.
        if (finite) level.setBlock(p, Blocks.AIR.defaultBlockState(), flags);
        level.setBlock(p, TfcCompat.translate(level, p, s), flags);
    }

    /**
     * Raises a column to {@code to} eighths over the sea, from where it stands. Returns the blocks set, 0 where there was
     * nothing to do, -1 where something stood in its way (then nothing at all was set).
     */
    static int raise(ServerLevel level, LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int z, int sea, int to,
                     boolean built, Rocks rocks) {
        int from = height(level, chunk, m, x, z, sea);
        if (from == NONE || to <= from) return 0;
        // The whole blocks it has, the whole blocks it shall have, and the sheet on top of them.
        int have = Math.floorDiv(from, WHOLE), want = Math.floorDiv(to, WHOLE), sheet = Math.floorMod(to, WHOLE);
        for (int h = have + 1; h <= want + (sheet > 0 ? 1 : 0); h++) {
            BlockState s = chunk.getBlockState(m.set(x, sea - 1 + h, z));
            if (!replaceable(s) && !s.is(ModBlocks.BASALT_LAYER.get()) || built && PlayerBuilt.contains(level, m)) return -1;
        }
        boolean finite = EruptionHandler.hasFiniteWater();
        int flags = flags(), n = 0;
        // The skin it had lies inside it now: where that shows one day (over and just under the sea) it takes its bed's rock.
        if (want > have && have >= -5) {
            BlockState was = chunk.getBlockState(m.set(x, sea - 1 + have, z)), in = rocks.at(x, have, z, false);
            if ((was.is(ModBlocks.VOLCANIC_BLACK_SAND.get()) || was.is(Blocks.MUD)) && !in.is(was.getBlock())
                    && !(built && PlayerBuilt.contains(level, m))) {
                level.setBlock(m.immutable(), TfcCompat.translate(level, m, in), flags);
                n++;
            }
        }
        for (int h = have + 1; h <= want; h++) {
            BlockPos p = new BlockPos(x, sea - 1 + h, z);
            put(level, p, rocks.at(x, h, z, h == want), finite, flags);
            n++;
        }
        BlockPos over = new BlockPos(x, sea + want, z);
        if (sheet > 0) {
            // Ash on ash and grit on grit: one kind over all of it hid what lies under.
            BlockState under = chunk.getBlockState(over.below());
            boolean ash = want > 0 && under.is(Blocks.TUFF);
            level.setBlock(over, ash ? ModBlocks.VOLCANIC_ASH.get().defaultBlockState().setValue(VolcanicAshBlock.LAYERS, sheet)
                    : ModBlocks.BASALT_LAYER.get().defaultBlockState().setValue(BasaltLayerBlock.LAYERS, sheet)
                    .setValue(BasaltLayerBlock.SMOOTH, true).setValue(BasaltLayerBlock.SAND, under.is(ModBlocks.VOLCANIC_BLACK_SAND.get()) || under.is(Blocks.MUD)), flags);
            n++;
        } else {
            n += cut(level, chunk, over, sea, flags);
        }
        return n;
    }

    /** What stood on ground now gone or risen: a plant cut off goes back to water under the sea's face, to air over it. */
    private static int cut(ServerLevel level, LevelChunk chunk, BlockPos over, int sea, int flags) {
        BlockPos.MutableBlockPos m = over.mutable();
        int n = 0;
        for (int i = 0; i < 40; i++, m.move(0, 1, 0)) {
            BlockState s = chunk.getBlockState(m);
            if (s.isAir() || s.is(Blocks.WATER) && s.getFluidState().isSource() || !replaceable(s)
                    || s.is(Blocks.ICE) || s.is(Blocks.FROSTED_ICE)) break;
            level.setBlock(m.immutable(), (m.getY() < sea ? Blocks.WATER : Blocks.AIR).defaultBlockState(), flags);
            n++;
        }
        return n;
    }

    /**
     * Lowers a column to {@code to} whole blocks over the sea: what is taken is sea again under its face and air over it.
     * Returns the blocks changed, or -1 where something of a player's stood in the way.
     */
    static int lower(ServerLevel level, LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int z, int sea, int to,
                     boolean built, Rocks rocks) {
        int from = height(level, chunk, m, x, z, sea);
        if (from == NONE || from <= to * WHOLE) return 0;
        int top = -Math.floorDiv(-from, WHOLE);
        for (int h = top + 1; h > to; h--) {
            BlockState s = chunk.getBlockState(m.set(x, sea - 1 + h, z));
            if (s.hasBlockEntity() || built && PlayerBuilt.contains(level, m)) return -1;
        }
        int flags = flags(), n = 0;
        // Whatever stood on it goes first, or it would be left hanging.
        for (int h = top + 8; h > to; h--) {
            BlockPos p = new BlockPos(x, sea - 1 + h, z);
            BlockState s = chunk.getBlockState(p);
            boolean wet = h <= 0;
            if (wet ? s.is(Blocks.WATER) && s.getFluidState().isSource() : s.isAir()) continue;
            if (h > top + 1 && !s.canBeReplaced()) continue;
            level.setBlock(p, (wet ? Blocks.WATER : Blocks.AIR).defaultBlockState(), flags);
            n++;
        }
        BlockPos skin = new BlockPos(x, sea - 1 + to, z);
        BlockState now = rocks.at(x, to, z, true);
        if (now != null && !chunk.getBlockState(skin).is(now.getBlock())) {
            level.setBlock(skin, TfcCompat.translate(level, skin, now), flags);
            n++;
        }
        return n;
    }

    /** The faults of a column, for the check a command runs: dry or running water under the face, water over it, a gap. */
    static void faults(LevelChunk chunk, BlockPos.MutableBlockPos m, int x, int z, int sea, int bed, int[] out) {
        int top = NONE;
        for (int h = 60; h >= bed; h--) {
            BlockState s = chunk.getBlockState(m.set(x, sea - 1 + h, z));
            boolean fluid = !s.getFluidState().isEmpty();
            if (top == NONE && (s.blocksMotion() && !s.is(Blocks.ICE))) top = h;
            if (top == NONE) {
                if (h <= 0 && !(fluid && s.getFluidState().isSource()) && !s.is(Blocks.ICE)) out[fluid ? 1 : 0]++;
                if (h > 0 && fluid) out[2]++;
            } else if (s.isAir() || fluid && !s.blocksMotion()) {
                out[3]++;
            }
        }
        out[4]++;
    }
}
