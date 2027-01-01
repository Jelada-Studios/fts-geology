// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/** The course of a wandering pipe (NATURAL_PIPES): what the vent's trace and the water need of it. */
class NaturalPipeTest {

    @Test
    void courseIsConnectedBoundedAndEndsInItsColumn() {
        for (long seed = 1; seed <= 40; seed++) {
            int x = 100 + (int) seed * 7, z = -50 + (int) seed * 3;
            for (int len : new int[]{6, 14, 30, 120, 330}) {
                List<BlockPos> cells = NaturalPipe.course(seed, x, z, -40, -40 + len, true, x - 2, x + 2, z - 2, z + 2);
                Set<Long> in = new HashSet<>();
                for (BlockPos p : cells) in.add(p.asLong());
                assertTrue(in.contains(new BlockPos(x, -40, z).asLong()), "bottom in its column");
                assertTrue(in.contains(new BlockPos(x, -40 + len, z).asLong()), "top in its column");
                for (BlockPos p : cells) {
                    assertTrue(Math.abs(p.getX() - x) <= 2 && Math.abs(p.getZ() - z) <= 2, "inside its bounds");
                    assertTrue(p.getY() >= -40 && p.getY() <= -40 + len);
                }
                // The last blocks under the mouth go straight up.
                for (int y = -40 + len - NaturalPipe.STRAIGHT_TOP + 1; y <= -40 + len; y++) {
                    if (y < -40) continue;
                    assertTrue(in.contains(new BlockPos(x, y, z).asLong()), "straight under the mouth at " + y);
                }
                assertEquals(cells.size(), connected(cells), "face-connected, seed " + seed + " length " + len);
                assertTrue(traceReachesTop(in, x, -40, z, -40 + len), "the trace climbs it, seed " + seed + " length " + len);
            }
        }
    }

    /** Cells reached from the first through shared faces. */
    private static int connected(List<BlockPos> cells) {
        Set<Long> in = new HashSet<>();
        for (BlockPos p : cells) in.add(p.asLong());
        Set<Long> seen = new HashSet<>();
        java.util.ArrayDeque<BlockPos> todo = new java.util.ArrayDeque<>();
        todo.add(cells.get(0));
        seen.add(cells.get(0).asLong());
        while (!todo.isEmpty()) {
            BlockPos p = todo.poll();
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos q = p.relative(d);
                if (in.contains(q.asLong()) && seen.add(q.asLong())) todo.add(q);
            }
        }
        return seen.size();
    }

    /** VentPathfinder's passive climb: straight up, else one across and up, else across where it climbs on. */
    private static boolean traceReachesTop(Set<Long> in, int x, int y, int z, int top) {
        BlockPos pos = new BlockPos(x, y, z);
        for (int steps = 0; steps < 2000 && pos.getY() < top; steps++) {
            BlockPos above = pos.above();
            if (in.contains(above.asLong())) {
                pos = above;
                continue;
            }
            BlockPos next = null;
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                if (in.contains(above.relative(d).asLong())) { next = above.relative(d); break; }
            }
            if (next == null) {
                for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    BlockPos side = pos.relative(d);
                    if (in.contains(side.asLong()) && in.contains(side.above().asLong())) { next = side; break; }
                }
            }
            if (next == null) return false;
            pos = next;
        }
        return pos.getY() == top && pos.getX() == x && pos.getZ() == z;
    }
}
