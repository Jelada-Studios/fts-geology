// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.worldgen.RiverWater;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.IntBinaryOperator;

/**
 * The way out of still water ({@link WorldgenRevision#EASY_WATERS}): half steps along the shores of the lakes and the calm
 * rivers, laid with the slopes' own ({@link SurfaceSlabs}).
 *
 * <p>The slopes' half steps keep off the water's edge, so the first land by a lake lay in whole blocks: level with the
 * water's top block and then a block up, or a whole block over the water at once, and a swimmer had to jump out. Along such
 * a shore the first land's top now lies half a block over the water's top block, whichever way it was laid:</p>
 * <ul>
 *   <li>{@link #ON}: ground level with the water's top block, a block of rise behind it: a slab goes on it. The column
 *   behind it takes one too where the rise begins only there.</li>
 *   <li>{@link #CUT}: ground a block over the water: its top block gives way to a slab, over the block under it, which
 *   stands as high as the water and holds it. The water touches the same blocks as before.</li>
 *   <li>{@link #WHOLE}: the column behind such a step keeps its whole block: with a half step of its own it stood a
 *   whole block over the shore's.</li>
 * </ul>
 *
 * <p>Half a block is as much as a swimmer needs. Tried with a player's own movement, forward and jump held, in the game's
 * water and in the rivers', from deep water and from shallow, square on and slantwise: ground level with the water's top
 * block and ground half a block over it were climbed every time and as fast, a whole block over it never. With forward
 * alone a swimmer sinks and gets out at none of them.</p>
 *
 * <p>Only soft ground, which has a slab of its own; only where the bank rises a block at a time; and only by water that
 * lies at one level round about, so neither at a fall nor along a steep, fast river. All of it is worked out from the river
 * network and the ground's own function, never from a block of the chunk beside.</p>
 */
final class ShoreSteps {

    private ShoreSteps() {}

    /** No water at a column. */
    static final int DRY = Integer.MIN_VALUE;
    static final byte NONE = 0, ON = 1, CUT = 2, WHOLE = 3;

    /** How far round a shore column its water is looked at, blocks: it is calm where it stands at one level there. */
    private static final int CALM = 6;
    /** The grid the water is read on: the chunk and two columns round it. */
    private static final int RING = 2, SIDE = 16 + 2 * RING;

    /** How far under the water beside it the ground of a bank the water's fill builds up may lie, blocks. */
    static final int BUILT = 2;

    /** The places round a shore column its water is looked at. */
    private static final int[][] ROUND = {{CALM, 0}, {-CALM, 0}, {0, CALM}, {0, -CALM}, {4, 4}, {4, -4}, {-4, 4}, {-4, -4}};
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    /** Whether the world being generated has them. */
    static boolean on() {
        return WorldgenRevision.has(WorldgenRevision.EASY_WATERS) && Relief.active();
    }

    /**
     * What is laid on a chunk's columns, by {@code dx * 16 + dz}, or null where no river's or lake's water lies in the
     * chunk or within two columns of it. {@code ground} gives the top block of the ground at a column, {@code water} the top block of
     * the river's or lake's water over it, or {@link #DRY}.
     */
    static byte[] plan(int minX, int minZ, IntBinaryOperator ground, IntBinaryOperator water) {
        int[] w = new int[SIDE * SIDE];
        boolean any = false;
        for (int i = 0; i < SIDE; i++) for (int j = 0; j < SIDE; j++) {
            any |= (w[i * SIDE + j] = water.applyAsInt(minX + i - RING, minZ + j - RING)) != DRY;
        }
        if (!any) return null;
        // The steps of the first land, in the chunk and one column round it, for the columns behind them.
        byte[] first = new byte[SIDE * SIDE];
        int[] level = new int[SIDE * SIDE];
        for (int i = 1; i < SIDE - 1; i++) for (int j = 1; j < SIDE - 1; j++) {
            int k = i * SIDE + j, top = shore(w, k);
            if (top == DRY) continue;
            int x = minX + i - RING, z = minZ + j - RING, high = Integer.MIN_VALUE, t = ground.applyAsInt(x, z);
            // Ground a little under the water beside it is built up to hold it (RiverWater).
            if (t < top && t >= top - BUILT) t = top;
            if (t != top && t != top + 1) continue;
            for (int[] d : SIDES) if (w[k + d[0] * SIDE + d[1]] == DRY) high = Math.max(high, ground.applyAsInt(x + d[0], z + d[1]));
            byte step = first(t, top, high);
            if (step == NONE && t != top || !calm(water, x, z, top)) continue;
            // Level ground by the water with no rise behind it yet: remembered, for the column behind it.
            first[k] = step == NONE ? WHOLE : step;
            level[k] = top;
        }
        byte[] out = new byte[256];
        for (int dx = 0; dx < 16; dx++) for (int dz = 0; dz < 16; dz++) {
            int k = (dx + RING) * SIDE + dz + RING;
            if (first[k] != NONE) {
                out[dx * 16 + dz] = first[k] == WHOLE ? NONE : first[k];
                continue;
            }
            if (w[k] != DRY) continue;
            boolean stepped = false;
            int top = DRY;
            for (int[] d : SIDES) {
                int n = k + d[0] * SIDE + d[1];
                if (first[n] == NONE) continue;
                top = level[n];
                stepped |= first[n] != WHOLE;
            }
            if (top == DRY || shoreOf(w, k)) continue;
            int x = minX + dx, z = minZ + dz, high = Integer.MIN_VALUE;
            for (int[] d : SIDES) if (w[k + d[0] * SIDE + d[1]] == DRY) high = Math.max(high, ground.applyAsInt(x + d[0], z + d[1]));
            out[dx * 16 + dz] = second(ground.applyAsInt(x, z), top, high, stepped);
        }
        return out;
    }

    /**
     * The step of the first land by water whose top block is at {@code water}: its ground's top block {@code t}, and the
     * highest ground beside it, {@code high}.
     */
    static byte first(int t, int water, int high) {
        if (t == water) return high == water + 1 ? ON : NONE;
        return t == water + 1 && high <= t ? CUT : NONE;
    }

    /** The column behind the first land; {@code stepped} where that has a half step. */
    static byte second(int t, int water, int high, boolean stepped) {
        if (t == water) return high == water + 1 ? ON : NONE;
        return t == water + 1 && stepped ? WHOLE : NONE;
    }

    /** The water a dry column stands beside, or {@link #DRY}: for none, and for water at two levels, where it falls. */
    private static int shore(int[] w, int k) {
        if (w[k] != DRY) return DRY;
        int top = DRY;
        for (int[] d : SIDES) {
            int n = w[k + d[0] * SIDE + d[1]];
            if (n == DRY || n == top) continue;
            if (top != DRY) return DRY;
            top = n;
        }
        return top;
    }

    private static boolean shoreOf(int[] w, int k) {
        for (int[] d : SIDES) if (w[k + d[0] * SIDE + d[1]] != DRY) return true;
        return false;
    }

    private static boolean calm(IntBinaryOperator water, int x, int z, int top) {
        for (int[] d : ROUND) {
            int n = water.applyAsInt(x + d[0], z + d[1]);
            if (n != DRY && n != top) return false;
        }
        return true;
    }

    /** The water as the generator lays it, for {@link #plan}. */
    static int water(int x, int z, int sea) {
        return RiverWater.topOf(x, z, sea);
    }

    /** Whether a slab is earth's or sand's: only soft ground is stepped by the water. */
    static boolean soft(BlockState slab) {
        Block b = slab.getBlock();
        return b == ModBlocks.GRASS_SLAB.get() || b == ModBlocks.COARSE_DIRT_SLAB.get() || b == ModBlocks.SAND_SLAB.get()
                || b == ModBlocks.RED_SAND_SLAB.get();
    }
}
