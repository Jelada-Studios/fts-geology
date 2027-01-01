// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The ground of a column a mountain was raised over, and what is not taken for ground on it. */
class RaisedGroundTest {

    @BeforeAll
    static void bootstrapMinecraft() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void rockSoilSnowAndWaterAreGround() {
        for (Block b : new Block[]{Blocks.ANDESITE, Blocks.TUFF, Blocks.GRAVEL, Blocks.GRASS_BLOCK, Blocks.PODZOL,
                Blocks.SNOW_BLOCK, Blocks.PACKED_ICE, Blocks.WATER, Blocks.LAVA}) {
            assertTrue(RaisedGround.stands(b.defaultBlockState()), b.toString());
        }
    }

    @Test
    void whatGrowsOrLiesOnItIsNot() {
        for (Block b : new Block[]{Blocks.AIR, Blocks.OAK_LEAVES, Blocks.GRASS, Blocks.DANDELION, Blocks.SNOW, Blocks.BEE_NEST,
                Blocks.RED_MUSHROOM_BLOCK, Blocks.MUSHROOM_STEM, Blocks.VINE}) {
            assertFalse(RaisedGround.stands(b.defaultBlockState()), b.toString());
        }
    }

    @Test
    void aNeighboursCrownOverTheEdgeDoesNotLiftTheGround() {
        // Rock to 167, a crown leaning in from the next chunk at 172 to 174: the ground is 167 with it and without it.
        assertEquals(167, RaisedGround.ground(y -> y <= 167, 174, -64));
        assertEquals(167, RaisedGround.ground(y -> y <= 167, 167, -64));
    }

    @Test
    void aColumnWithNothingInItHasNoGround() {
        assertEquals(-65, RaisedGround.ground(y -> false, 100, -64));
    }
}
