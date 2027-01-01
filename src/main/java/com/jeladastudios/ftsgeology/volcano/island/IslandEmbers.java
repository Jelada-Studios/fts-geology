// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.compat.dh.QuakeFarView;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.volcano.IslandLava;
import com.jeladastudios.ftsgeology.volcano.lava.CoolOrder;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.Arrays;

/**
 * The lava left molten on an island whose flow is gone (round 422): the world was closed while it went cold, and a flow is
 * not saved. Such lava sets by its own rule on a random tick, which comes only near a player, and an island's chunks are
 * held with nobody there; and it set here and there and not from its edges. So once, when the island settles with no flow
 * of its own running, its columns are looked through a few hundred a tick, and what is molten on them goes cold over what
 * is left of the lava's time, in the order the flow would have kept ({@link CoolOrder}). Nothing of it is saved: a world
 * closed again in the midst of it looks again.
 */
final class IslandEmbers {

    /** Columns looked through a tick, how far down a column, and the most set or crusted a tick; hurried, more. */
    private static final int LOOKS = 400, DEEP = 40, MOST = 24, HURRIED = 10;

    private int looked;
    private final IntArrayList xs = new IntArrayList(), zs = new IntArrayList(), ys = new IntArrayList(), thick = new IntArrayList();
    /** When each column takes its next step, in ticks at the usual pace over its number and the stage it takes; sorted. */
    private long[] at;
    private int next;
    private double clock;

    /** One tick of it; whether nothing of it is left. {@code left}: the ticks at the usual pace it has. */
    boolean tick(ServerLevel level, SeaIsland island, BlockPos.MutableBlockPos m, int pace, double left, boolean hurry) {
        if (at == null) {
            if (!look(level, island, m, hurry ? HURRIED * LOOKS : LOOKS)) return false;
            layOut(island, left);
        }
        clock += pace;
        for (int n = hurry ? HURRIED * MOST : MOST; n > 0 && next < at.length && (hurry || (at[next] >>> 32) <= clock); n--) {
            int i = (int) (at[next] & 0xFFFFFFFFL) >>> 2, stage = (int) (at[next] & 3);
            int x = xs.getInt(i), z = zs.getInt(i);
            if (!Loaded.chunk(level, x >> 4, z >> 4)) return false;
            next++;
            set(level, m, x, ys.getInt(i), z, stage);
        }
        return next >= at.length;
    }

    /** Looks through the next columns of the island's square for molten lava; whether all of them have been. */
    private boolean look(ServerLevel level, SeaIsland island, BlockPos.MutableBlockPos m, int many) {
        int half = (int) island.foot(), wide = 2 * half + 1;
        for (; many > 0 && looked < wide * wide; many--, looked++) {
            int x = island.plan.x() - half + looked / wide, z = island.plan.z() - half + looked % wide;
            if (!Loaded.chunk(level, x >> 4, z >> 4)) return false;
            int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, t = 0;
            if (y < level.getSeaLevel() - 1) continue;
            boolean top = true;
            // Down to the sea's face: an island's lava lies nowhere lower.
            for (int k = 0; k < DEEP && y - k >= level.getSeaLevel() - 1; k++) {
                BlockState s = level.getBlockState(m.set(x, y - k, z));
                if (!s.is(ModBlocks.MOLTEN_LAVA.get())) {
                    top = false;
                    continue;
                }
                // Buried by a later pour or what fell on it: nobody sees it set.
                if (top) t += s.getValue(MoltenLavaBlock.LAYERS);
                else level.setBlock(m.immutable(), MoltenLavaBlock.orphanRock(level, m.immutable(), s), 2);
            }
            if (t == 0) continue;
            xs.add(x);
            zs.add(z);
            ys.add(y);
            thick.add(t);
        }
        return looked >= wide * wide;
    }

    private void layOut(SeaIsland island, double left) {
        int n = xs.size();
        float[] share = CoolOrder.shares(xs.toIntArray(), zs.toIntArray(), thick.toIntArray(), new boolean[n],
                island.plan.x(), island.plan.z(), island.plan.seed());
        at = new long[3 * n];
        for (int i = 0; i < n; i++) {
            at[3 * i] = step(CoolOrder.SKINS * share[i] * left, i, MoltenLavaBlock.CRUSTED);
            at[3 * i + 1] = step(CoolOrder.CRUSTS * share[i] * left, i, MoltenLavaBlock.HOT_CRUST);
            at[3 * i + 2] = step(share[i] * left, i, 3);
        }
        Arrays.sort(at);
        if (n > 0) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("SEA_ISLAND {} lava left by a closed world: {} columns go cold in {} ticks at the usual pace",
                    island.id, n, Math.round(left));
        }
    }

    private static long step(double at, int column, int stage) {
        return (long) at << 32 | (long) column << 2 | stage;
    }

    /** A column's next step: its molten blocks under a further crust, or set. One a flow answers for again is the flow's. */
    private static void set(ServerLevel level, BlockPos.MutableBlockPos m, int x, int y, int z, int stage) {
        if (IslandLava.owned(level, x, z)) return;
        for (int k = 0; k < DEEP && y - k >= level.getSeaLevel() - 1; k++) {
            BlockState s = level.getBlockState(m.set(x, y - k, z));
            if (!s.is(ModBlocks.MOLTEN_LAVA.get())) {
                // Its top may have set by itself: what is molten under it sets with the column.
                if (stage == 3) continue;
                break;
            }
            BlockPos p = m.immutable();
            if (stage == 3) {
                level.setBlock(p, MoltenLavaBlock.orphanRock(level, p, s), 2);
            } else if (s.getValue(MoltenLavaBlock.STAGE) < stage) {
                level.setBlock(p, s.setValue(MoltenLavaBlock.STAGE, stage), 2);
            }
        }
        QuakeFarView.markChunk(level, x >> 4, z >> 4);
    }
}
