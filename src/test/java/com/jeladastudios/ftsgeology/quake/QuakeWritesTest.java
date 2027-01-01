// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuakeWritesTest {

    /** A door's or a tall plant's halves find each other. */
    @Test
    void halvesAreOverAndUnder() {
        assertEquals(Direction.UP, QuakeWrites.halfPartner(DoubleBlockHalf.LOWER));
        assertEquals(Direction.DOWN, QuakeWrites.halfPartner(DoubleBlockHalf.UPPER));
    }

    /** A bed faces from its foot to its head, as BedBlock's own neighbour direction has it. */
    @Test
    void bedHalvesFaceEachOther() {
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            assertEquals(facing, QuakeWrites.bedPartner(BedPart.FOOT, facing));
            assertEquals(facing.getOpposite(), QuakeWrites.bedPartner(BedPart.HEAD, facing));
        }
    }

    /** A double chest's halves, as ChestBlock.getConnectedDirection: the left half's partner clockwise of its facing. */
    @Test
    void chestHalvesSitSideBySide() {
        assertEquals(Direction.EAST, QuakeWrites.chestPartner(ChestType.LEFT, Direction.NORTH));
        assertEquals(Direction.WEST, QuakeWrites.chestPartner(ChestType.RIGHT, Direction.NORTH));
        assertNull(QuakeWrites.chestPartner(ChestType.SINGLE, Direction.NORTH));
        for (Direction facing : Direction.Plane.HORIZONTAL) {
            // Each half points at the other: left of one is right of the other, the way round.
            Direction left = QuakeWrites.chestPartner(ChestType.LEFT, facing);
            Direction right = QuakeWrites.chestPartner(ChestType.RIGHT, facing);
            assertEquals(left.getOpposite(), right);
        }
    }

    /** What was lifted is laid only into a block entity of its own kind. */
    @Test
    void liftedContentsGoOnlyToTheirOwnKind() {
        ResourceLocation chest = new ResourceLocation("minecraft", "chest");
        assertTrue(QuakeWrites.sameKind(chest, "minecraft:chest"));
        assertFalse(QuakeWrites.sameKind(chest, "minecraft:barrel"));
        assertFalse(QuakeWrites.sameKind(null, "minecraft:chest"));
        // A tag without an id (saved before ids were kept) is taken by whatever stands there, as before.
        assertTrue(QuakeWrites.sameKind(chest, ""));
    }
}
