// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.heating;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * What closes a room, for the radiators' lines of sight (round 277 for a player in Tough As Nails, round 278 for a
 * crop): a radiator warms only what it can see, since the radiator index is a box and knows nothing of walls. Needs no
 * other mod, so the crops can ask it where Tough As Nails is not installed.
 */
public final class RoomCells {

    private RoomCells() {}

    /**
     * Whether a block closes a room: a shut door, trapdoor or gate (an open one is a gap; Tough As Nails lets warmth
     * through doors, but a shut door keeps it in), any slab, stair, wall, pane or bars, and every other block whose
     * shape is a full block (stone, glass, leaves), a radiator among them (it is a whole block; named here so that it
     * stays a wall if its shape is ever made thinner). Air, fluids, carpets, snow layers, torches, chests, beds,
     * fences and plants do not.
     */
    public static boolean closes(BlockState s, BlockGetter level, BlockPos p) {
        if (s.isAir()) return false;
        Block b = s.getBlock();
        if (b instanceof RadiatorBlock) return true;
        if (b instanceof DoorBlock || b instanceof TrapDoorBlock || b instanceof FenceGateBlock) {
            return !s.hasProperty(BlockStateProperties.OPEN) || !s.getValue(BlockStateProperties.OPEN);
        }
        if (b instanceof SlabBlock || b instanceof StairBlock || b instanceof WallBlock || b instanceof IronBarsBlock) return true;
        return s.isCollisionShapeFullBlock(level, p);
    }

    /**
     * How far across a radiator under the floor warms the soil over it, blocks: one laid two or three blocks under a
     * crop, under its field, keeps it without being in sight, as under-floor heating does.
     */
    public static final int UNDER_FLOOR = 2;

    /**
     * Whether a hot radiator at {@code radiator} keeps a crop at {@code crop} (round 278): it lies under the crop's
     * field within {@link #UNDER_FLOOR} across, or it is in sight of the crop -- a clear line from the crop's cell, or
     * from the cell over it when that one is open too (a low ceiling over a stacked farm is not a window), to the
     * radiator or the open cell on top of it ({@link RadiatorWarmth#clear}). So a field outside the heated room's wall
     * is not in the room. Reads the blocks between; the caller has made sure they are loaded.
     */
    public static boolean keeps(BlockGetter level, BlockPos crop, BlockPos radiator) {
        int x = crop.getX(), y = crop.getY(), z = crop.getZ();
        int rx = radiator.getX() - x, ry = radiator.getY() - y, rz = radiator.getZ() - z;
        if (ry <= -2 && Math.abs(rx) <= UNDER_FLOOR && Math.abs(rz) <= UNDER_FLOOR) return true;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        RadiatorWarmth.Cells cells = (dx, dy, dz) -> closes(level.getBlockState(m.set(x + dx, y + dy, z + dz)), level, m);
        int tops = cells.closes(0, 1, 0) ? 0 : 1;
        for (int oy = 0; oy <= tops; oy++) {
            if (RadiatorWarmth.clear(cells, 0, oy, 0, rx, ry, rz, false)) return true;
            if (RadiatorWarmth.clear(cells, 0, oy, 0, rx, ry + 1, rz, true)) return true;
        }
        return false;
    }
}
