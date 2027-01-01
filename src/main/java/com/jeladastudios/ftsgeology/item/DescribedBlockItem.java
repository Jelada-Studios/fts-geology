// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * A block item that says in its tooltip how it is used, in a few short lines ({@code <block key>.tooltip.1} and on):
 * a turbine does nothing on its own, and nothing about it says it wants a well. A line for another mod
 * ({@code <block key>.tooltip.<mod id>}) is added only when that mod is there.
 */
public class DescribedBlockItem extends BlockItem {

    private final int lines;
    private final String[] mods;

    public DescribedBlockItem(Block block, Properties props, int lines, String... mods) {
        super(block, props);
        this.lines = lines;
        this.mods = mods;
    }

    @Override
    public void appendHoverText(ItemStack stack, @Nullable Level level, List<Component> tooltip, TooltipFlag flag) {
        describe(getDescriptionId(), lines, mods, tooltip);
    }

    /** The lines under a block's description id: {@code lines} numbered ones, then one for each of {@code mods} that is loaded. */
    static void describe(String id, int lines, String[] mods, List<Component> tooltip) {
        for (int i = 1; i <= lines; i++) {
            tooltip.add(Component.translatable(id + ".tooltip." + i).withStyle(ChatFormatting.GRAY));
        }
        for (String mod : mods) {
            if (ModList.get().isLoaded(mod)) {
                tooltip.add(Component.translatable(id + ".tooltip." + mod).withStyle(ChatFormatting.GRAY));
            }
        }
    }
}
