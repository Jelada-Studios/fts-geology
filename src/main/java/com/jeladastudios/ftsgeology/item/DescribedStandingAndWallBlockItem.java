// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.item;

import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.StandingAndWallBlockItem;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * {@link DescribedBlockItem} for a block that stands on the ground or hangs on a wall (a sign, a weather instrument):
 * one item, the block that fits where it is put. The tooltip lines are the standing block's.
 */
public class DescribedStandingAndWallBlockItem extends StandingAndWallBlockItem {

    private final int lines;

    public DescribedStandingAndWallBlockItem(Block standing, Block wall, Properties props, int lines) {
        super(standing, wall, props, Direction.DOWN);
        this.lines = lines;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        DescribedBlockItem.describe(getDescriptionId(), lines, new String[0], tooltip);
    }
}
