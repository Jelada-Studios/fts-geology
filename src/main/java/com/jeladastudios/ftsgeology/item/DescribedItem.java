// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.item;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * An item, not a block, that says in its tooltip what it is and what it is for, as {@link DescribedBlockItem} does for
 * blocks ({@code <item key>.tooltip.1} and on; a line for another mod, {@code <item key>.tooltip.<mod id>}, only when
 * that mod is there): quicklime and pozzolana are nothing on their own until they are mixed.
 */
public class DescribedItem extends Item {

    private final int lines;
    private final String[] mods;

    public DescribedItem(Properties props, int lines, String... mods) {
        super(props);
        this.lines = lines;
        this.mods = mods;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        DescribedBlockItem.describe(getDescriptionId(), lines, mods, tooltip);
    }
}
