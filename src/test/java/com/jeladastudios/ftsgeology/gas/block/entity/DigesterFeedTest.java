// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.gas.block.entity;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.items.ItemStackHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** What hoppers and pipes may do with a digester's store. */
class DigesterFeedTest {

    @BeforeAll
    static void game() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void itIsFedAndNotEmptied() {
        ItemStackHandler items = new ItemStackHandler(2);
        var feed = new BiogasDigesterBlockEntity.FeedOnly(items);
        assertTrue(feed.insertItem(0, new ItemStack(Items.ROTTEN_FLESH, 5), false).isEmpty());
        assertEquals(5, items.getStackInSlot(0).getCount());
        assertTrue(feed.extractItem(0, 1, false).isEmpty());
        assertEquals(5, feed.getStackInSlot(0).getCount());
        assertEquals(1, items.extractItem(0, 1, false).getCount());
    }
}
